package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.BoardOverviewCache.Overview;
import org.tubalabs.canai.http.ticket.ReleaseCandidatePage;

@Component
@RequiredArgsConstructor
public final class LiveViews {
  private final NavigationCounts navigation;
  private final DisplaySession display;
  private final BoardTicketManager tickets;
  private final BoardOverviewCache overviews;
  private final BoardController controller;
  private final TicketProgress progress;
  private final LiveMarkup markup;
  private final RestartAdmission admission;

  public LiveView subscribe(String key, String path) throws IOException {
    if (key.equals("nav:all")) {
      return navigation.subscribe(display.navigation());
    }
    final String[] parts = key.split(":", 3);
    final BoardBaseDbo board = display.board(parts[1]);
    final String value = parts.length > 2 ? parts[2] : "";
    final LiveView.Reader reader = switch (parts[0]) {
      case "board" -> board(board, path, value.isEmpty()
          ? Optional.empty() : Optional.of(UUID.fromString(value)));
      case "progress" -> estimates(board);
      case "review" -> fragment(board, true, store -> {
        final ModelAndView page = new ModelAndView().addObject("board", board);
        if (value.isEmpty()) {
          ReleaseCandidatePage.pending(page, store);
        } else {
          ReleaseCandidatePage.captured(page, store, new TicketId(value));
        }
        return markup.render(path, "fragments/tickets", "releasePanel", page.getModel());
      });
      case "repair" -> fragment(board, false, store -> {
        final TicketId id = new TicketId(value);
        final TicketRepairView repair = TicketRepairView.read(store, store.metadata(id),
            Optional.empty());
        return markup.render(path, "fragments/repair", "history", Map.of("repair", repair));
      });
      default -> throw new IllegalArgumentException("Unknown subscription");
    };
    return new LiveView(Set.of(board.id()), reader);
  }

  private LiveView.Reader fragment(BoardBaseDbo board, boolean review,
      Function<TicketGitRepoStorage, String> render) {
    return new LiveView.Reader() {
      private UUID revision;
      private String last;
      private boolean aiOnly;

      @Override
      public Optional<Object> read() throws IOException {
        final boolean useAi = review && overviews.live(board).settings()
            .filter(BoardSettingsDbo::aiOnlyTesting).isPresent();
        if (revision != null && aiOnly == useAi
            && tickets.displayRevision(board).filter(revision::equals).isPresent()) {
          return Optional.empty();
        }
        final TicketGitRepoStorage store = tickets.display(board);
        final String html = render.apply(store);
        revision = store.displayRevision();
        aiOnly = useAi;
        if (html.equals(last)) {
          return Optional.empty();
        }
        last = html;
        return Optional.of(html);
      }
    };
  }

  private LiveView.Reader estimates(BoardBaseDbo board) {
    return new LiveView.Reader() {
      private Map<String, Estimate> previous;

      @Override
      public Optional<Object> read() {
        final Map<String, Estimate> current = progress.observe(board.id());
        if (current.equals(previous)) {
          return Optional.empty();
        }
        final Map<String, Estimate> delta = new HashMap<>(current);
        if (previous != null) {
          delta.entrySet().removeAll(previous.entrySet());
          previous.keySet().stream().filter(id -> !current.containsKey(id))
              .forEach(id -> delta.put(id, null));
        }
        previous = current;
        return Optional.of(delta);
      }
    };
  }

  private record BoardUpdate(UUID instance, String html) {
  }

  private LiveView.Reader board(BoardBaseDbo board, String path, Optional<UUID> creation) {
    return new LiveView.Reader() {
      private BoardController.Inputs inputs;
      private BoardPoll.View previous;

      @Override
      public Optional<Object> read() throws IOException {
        final Overview overview = overviews.live(board);
        final ExtendedModelMap model = new ExtendedModelMap();
        final BoardPlacement placement = controller.placement(overview.board());
        final BoardController.Inputs next = controller.live(overview, placement, model, creation,
            inputs);
        if (next.equals(inputs)) {
          return Optional.empty();
        }
        inputs = next;
        final BoardPoll.View view = BoardPoll.View.from(model, (BoardRows) model.get("boardRows"));
        if (view.equals(previous)) {
          return Optional.empty();
        }
        model.addAttribute("liveBoard", true);
        model.addAttribute("reuseCards", view.reusable(previous));
        final String html = markup.render(path, "board/index", "liveBoard", model);
        previous = view;
        return Optional.of(new BoardUpdate(admission.status().instance(), html));
      }
    };
  }
}

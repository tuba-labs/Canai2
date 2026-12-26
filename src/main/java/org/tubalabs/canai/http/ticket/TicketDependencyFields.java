package org.tubalabs.canai.http.ticket;

import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@Component
@RequiredArgsConstructor
final class TicketDependencyFields {
  private final BoardTicketManager tickets;
  private final DependencyGate dependencies;
  private final Optional<TicketWorkerActivity> activity;

  ModelAndView render(ModelAndView view, BoardBaseDbo board, TicketRegistrationForm form,
      TicketMetadata owner, TicketGitRepoStorage pinned) {
    if (owner != null && owner.status() != TicketStatus.TODO) {
      view.addObject("writeProtected", true);
    }
    final Map<String, String> reasons = new HashMap<>();
    final Map<String, String> titles = new HashMap<>();
    view.addObject("dependencyReasons", reasons).addObject("dependencyTitles", titles);
    try {
      final Optional<TicketGitRepoStorage> display = pinned == null
          ? tickets.cachedDisplay(board) : Optional.of(pinned.display());
      if (display.isEmpty()) {
        return view.addObject("dependenciesUnavailable", true);
      }
      final TicketGitRepoStorage store = display.orElseThrow();
      SeeFields.populate(view, store, form.see());
      final DependencyGate.Snapshot snapshot = dependencies.display(board, store);
      for (final String link : form.dependsOn()) {
        try {
          final TicketId id = new TicketId(link);
          if (store.historyLoading(id)) {
            reasons.put(link, "Loading ticket history. Check again shortly.");
            continue;
          }
          reasons.put(link, snapshot.reason(id));
          if (store.dependencies().acceptedParents(id).isEmpty()) {
            titles.put(link, store.metadata(id).title());
          }
        } catch (final IllegalArgumentException invalid) {
          reasons.put(link, "Choose a full ticket ID on this board.");
        } catch (final NoSuchElementException | TicketStorageException missing) {
          reasons.put(link, "Restore the prerequisite or remove this link.");
        }
      }
      if (owner != null) {
        view.addObject("dependencyReviews", store.reviews().history(owner.id()).reversed());
        if (activity.filter(engine -> engine.activeTickets(board.id()).contains(owner.id()))
            .isEmpty()) {
          view.addObject("dependencyDecision", snapshot.forCard(owner));
        }
        if (owner.status() != TicketStatus.TODO
            || store.batches().pending(owner.id()).isPresent()) {
          return view.addObject("writeProtected", true);
        }
      }
      return view.addObject("dependenciesPartial", store.displayIncomplete())
          .addObject("dependencyTargets", store.cachedHeaders().stream()
              .filter(ticket -> ticket.type() != TicketType.RELEASE_CANDIDATE
                  && ticket.health().filter(state -> state.investigating() || state.noChanges())
                      .isEmpty() && ticket.type() != TicketType.DREAMING).toList());
    } catch (final TicketStorageException unavailable) {
      return view.addObject("dependenciesUnavailable", true);
    }
  }
}

package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.BoardBaseDbo;
import org.tubalabs.canai.app.BoardBaseService;
import org.tubalabs.canai.app.BoardTicketManager;
import org.tubalabs.canai.app.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.actions.TicketActionManager;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@Controller
@RequiredArgsConstructor
@Slf4j
class BoardController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final TicketActionManager actions;

  @GetMapping("/")
  String home(Model model) throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final List<BoardBaseDbo> registered = boards.list();
    if (!registered.isEmpty()) {
      return "redirect:/r/" + registered.getFirst().id() + "/";
    }
    model.addAttribute("boards", registered);
    return "board/index";
  }

  @GetMapping("/r/{id}/")
  String board(@PathVariable("id") String id, HttpSession session, Model model) throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    model.addAttribute("board", board);
    try {
      final TicketGitRepoStorage repository = tickets.forBoard(board);
      final List<TicketMetadata> active = repository.tickets().listActive();
      model.addAttribute("ticketCategories", repository.categories()
          .listForTickets(active.stream().map(TicketMetadata::id).toList()));
      final Map<TicketId, TicketInputDbo> waiting = new HashMap<>();
      final Map<TicketId, String> questionPreviews = new HashMap<>();
      for (final TicketMetadata ticket : active) {
        if (ticket.status() == TicketStatus.RUNNING) {
          try {
            repository.input().current(ticket.id()).ifPresent(input -> {
              waiting.put(ticket.id(), input);
              if (input.state() == State.AWAITING_ANSWERS && input.questionCount() == 1) {
                repository.inputQuestions().list(ticket.id(), input.id()).stream().findFirst()
                    .ifPresent(question -> questionPreviews.put(ticket.id(), question.question()));
              }
            });
          } catch (final TicketDataException e) {
            // The repository reports unreadable data through Problems.
          }
        }
      }
      model.addAttribute("ticketInput", waiting);
      model.addAttribute("questionPreviews", questionPreviews);
      model.addAttribute("ticketsByStatus", active.stream()
          .sorted(Comparator.comparing((TicketMetadata ticket) -> ticket.created().toInstant())
              .reversed().thenComparing(ticket -> ticket.id().value()))
          .collect(Collectors.groupingBy(ticket ->
              waiting.containsKey(ticket.id()) ? "NEEDS_INPUT" : ticket.status().name())));
      model.addAttribute("ticketActions", actions);
      model.addAttribute("ticketToken", FormToken.forSession(session));
      model.addAttribute("priorities", TicketPriority.values());
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not list tickets for board {}", id, e);
      model.addAttribute("ticketLoadError", true);
    }
    return "board/index";
  }
}

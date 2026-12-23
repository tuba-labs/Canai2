package org.tubalabs.canai.http.dashboard;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@Controller
@RequiredArgsConstructor
class InterviewController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final InvestigationManager investigations;

  @GetMapping("/r/{id}/interviews")
  ModelAndView agreement(@PathVariable String id) throws IOException {
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final InterviewResults chat = investigations.interviewResults(board);
    final InterviewResults input = results(tickets.forBoard(board));
    final InterviewResults total = chat.plus(input);
    return new ModelAndView("board/interviews").addObject("board", board)
        .addObject("empty", total.comparable() == 0)
        .addObject("rows", List.of(new Row("Entire board", total),
            new Row("Investigations", chat), new Row("Needs input", input)));
  }

  private static InterviewResults results(TicketGitRepoStorage store) {
    final Stream<TicketMetadata> archived = store.history().archiveMonths().stream()
        .flatMap(month -> store.history().listArchived(month).stream());
    return Stream.concat(store.tickets().listActive().stream(), archived).map(TicketMetadata::id)
        .distinct().flatMap(id -> store.input().history(id).stream())
        .filter(round -> round.state() == TicketInputDbo.State.RESUMED)
        .flatMap(round -> round.results().stream())
        .reduce(InterviewResults.EMPTY, InterviewResults::plus);
  }

  record Row(String label, InterviewResults results) {
    public String rate(long count) {
      if (results.comparable() == 0) {
        return "0";
      }
      final NumberFormat percent = NumberFormat.getPercentInstance(Locale.ROOT);
      percent.setMaximumFractionDigits(1);
      return count + " (" + percent.format((double) count / results.comparable()) + ")";
    }
  }
}

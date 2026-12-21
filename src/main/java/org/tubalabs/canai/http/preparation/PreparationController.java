package org.tubalabs.canai.http.preparation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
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
import org.tubalabs.canai.board.ticket.history.TicketPreparationDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.preparation.Preparation;

@Controller
@RequiredArgsConstructor
class PreparationController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final InvestigationManager investigations;

  @GetMapping("/r/{id}/preparation")
  ModelAndView benchmarks(@PathVariable String id) throws IOException {
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final List<Preparation> timings = new ArrayList<>(investigations.preparations(board));
    final Stream<TicketMetadata> archived = store.history().archiveMonths().stream()
        .flatMap(month -> store.history().listArchived(month).stream());
    Stream.concat(store.tickets().listActive().stream(), archived).map(TicketMetadata::id)
        .distinct().flatMap(key -> store.preparations().list(key).stream())
        .map(TicketPreparationDbo::timing).forEach(timings::add);
    return new ModelAndView("board/preparation").addObject("board", board)
        .addObject("benchmarks", PreparationBenchmarks.summarize(timings));
  }
}

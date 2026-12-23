package org.tubalabs.canai.http.dashboard;

import java.io.IOException;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.input.InterviewResults;

@Controller
@RequiredArgsConstructor
class InterviewController {
  private final BoardBaseService boards;
  private final InterviewHistory history;

  @GetMapping("/r/{id}/interviews")
  ModelAndView agreement(@PathVariable String id) throws IOException {
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final InterviewReport report = history.report(board, time -> true);
    final InterviewResults total = report.total();
    return new ModelAndView("board/interviews").addObject("board", board)
        .addObject("empty", total.comparable() == 0)
        .addObject("rows", List.of(new Row("Entire board", total),
            new Row("Investigations", report.investigation()),
            new Row("Needs input", report.needsInput())));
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

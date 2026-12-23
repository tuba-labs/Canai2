package org.tubalabs.canai.http.dashboard;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.metrics.history.ResourceHistory;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.app.usage.UsageReport;

@Controller
@RequestMapping("/r/{id}/dashboard")
@RequiredArgsConstructor
class DashboardController {
  private final BoardBaseService boards;
  private final UsageHistory history;
  private final ResourceHistory resources;
  private final InterviewHistory interviews;

  @GetMapping
  String page(@PathVariable String id, Model model) throws IOException {
    model.addAttribute("board", board(id));
    model.addAttribute("boards", boards.list());
    return "board/dashboard";
  }

  @GetMapping("/snapshot")
  @ResponseBody
  DashboardSnapshot snapshot(@PathVariable String id, @RequestParam Map<String, String> params)
      throws IOException {
    final BoardBaseDbo board = board(id);
    final DashboardPeriod period = DashboardPeriod.parse(params);
    final long from = period.from();
    final long to = period.to();
    final UsageReport report = history.report(board.id(), from, to, params);
    return DashboardSnapshot.of(from, to, period.at(), history.started(), report,
        resources.report(from, to, period.at()), interviews.report(board, from, to)
            .orElse(null));
  }

  @GetMapping("/executions")
  @ResponseBody
  List<DashboardSnapshot.Execution> executions(@PathVariable String id,
      @RequestParam Map<String, String> params) throws IOException {
    final long from = DashboardPeriod.number(params, "from");
    final long to = DashboardPeriod.number(params, "to");
    if (from < 0 || to <= from || from / 3_600_000 != (to - 1) / 3_600_000) {
      throw DashboardPeriod.invalid();
    }
    return history.details(board(id).id(), from, to, params).stream()
        .map(DashboardSnapshot.Execution::of).toList();
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }
}

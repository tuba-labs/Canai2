package org.tubalabs.canai.http.dashboard;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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
    final Instant now = Instant.now();
    final long end = now.toEpochMilli() + 1;
    final String range = params.getOrDefault("range", "7d");
    final long to = "custom".equals(range) ? Math.min(end, number(params, "to")) : end;
    final long from = switch (range) {
      case "custom" -> number(params, "from");
      case "15m" -> end - Duration.ofMinutes(15).toMillis();
      case "current" -> now.truncatedTo(ChronoUnit.HOURS).toEpochMilli();
      case "1h" -> end - Duration.ofHours(1).toMillis();
      case "6h" -> end - Duration.ofHours(6).toMillis();
      case "24h" -> end - Duration.ofDays(1).toMillis();
      case "7d" -> end - Duration.ofDays(7).toMillis();
      case "30d" -> end - Duration.ofDays(30).toMillis();
      case "90d" -> end - Duration.ofDays(90).toMillis();
      case "1y" -> now.atZone(ZoneOffset.UTC).minusYears(1).toInstant().toEpochMilli() + 1;
      default -> throw invalid();
    };
    if (from < 0 || from >= to || to - from > Duration.ofDays(366).toMillis()) {
      throw invalid();
    }
    final UsageReport report = history.report(board.id(), from, to, params);
    return DashboardSnapshot.of(from, to, now.toEpochMilli(), history.started(), report,
        resources.report(from, to, now.toEpochMilli()), interviews.report(board, from, to)
            .orElse(null));
  }

  @GetMapping("/executions")
  @ResponseBody
  List<DashboardSnapshot.Execution> executions(@PathVariable String id,
      @RequestParam Map<String, String> params) throws IOException {
    final long from = number(params, "from");
    final long to = number(params, "to");
    if (from < 0 || to <= from || from / 3_600_000 != (to - 1) / 3_600_000) {
      throw invalid();
    }
    return history.details(board(id).id(), from, to, params).stream()
        .map(DashboardSnapshot.Execution::of).toList();
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private static long number(Map<String, String> params, String key) {
    try {
      return Long.parseLong(params.get(key));
    } catch (final NumberFormatException invalid) {
      throw invalid();
    }
  }

  private static ResponseStatusException invalid() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid dashboard range");
  }
}

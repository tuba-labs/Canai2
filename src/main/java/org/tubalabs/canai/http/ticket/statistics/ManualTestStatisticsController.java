package org.tubalabs.canai.http.ticket.statistics;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.statistics.ReportItem;
import org.tubalabs.canai.http.statistics.SelectionReport;

@Controller
@RequiredArgsConstructor
class ManualTestStatisticsController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;
  private final ModelPricingService pricing;

  @PostMapping("/r/{id}/tickets/statistics")
  String statistics(@PathVariable String id, @RequestParam(required = false) List<String> selected,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      @RequestParam(defaultValue = "false") boolean download, HttpServletResponse response,
      Model model, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the board before viewing statistics.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    if (selected == null || selected.isEmpty()) {
      return "redirect:/r/{id}/";
    }
    final List<SelectedTest> checks = selected.stream()
        .map(SelectedTest::parse).distinct().toList();
    final TicketGitRepoStorage store = tickets.display(board);
    final TicketCostEstimator estimator = new TicketCostEstimator(pricing);
    try {
      model.addAttribute("board", board);
      final OffsetDateTime asOf = store.timeLog().now();
      final long now = StatisticsRun.millis(asOf);
      final List<ReportItem> items = checks.stream()
          .map(check -> check.read(store, estimator, now)).toList();
      model.addAttribute("report", SelectionReport.from(items, asOf));
      model.addAttribute("investigation", false);
      if (download) {
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"manual-test-statistics.html\"");
        return "board/statistics-report";
      }
      model.addAttribute("ticketToken", token);
      model.addAttribute("checks", checks.stream()
          .map(check -> check.id().value() + ":" + check.iteration()).toList());
      return "board/statistics";
    } catch (final NoSuchElementException | TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError",
          "The Ready for RC selection changed. Select tickets again to view statistics.");
    } catch (final TicketStorageException e) {
      redirect.addFlashAttribute("ticketActionError",
          "Could not read statistics for all selected tickets. See Problems.");
    }
    return "redirect:/r/{id}/";
  }
}

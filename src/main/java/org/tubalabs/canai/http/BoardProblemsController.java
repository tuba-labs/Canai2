package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.InstructionReview;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.deployment.DeploymentLogs;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache.Report;
import org.tubalabs.canai.app.notification.problems.ProblemChecks;
import org.tubalabs.canai.app.notification.settings.MatrixDeviceSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HookProblems;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.submission.PromptWarningDbo;
import org.tubalabs.canai.app.submission.PromptWarnings;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

@Controller
@RequiredArgsConstructor
class BoardProblemsController {
  private final BoardBaseService boards;
  private final StartupChecks startup;
  private final InstructionReview instructions;
  private final JobHistory history;
  private final BoardSettingsManager settings;
  private final BoardProblemCache cache;
  private final ProblemChecks scans;
  private final HookProblems hooks;
  private final DeploymentLogs deployments;
  private final BoardReadiness readiness;
  private final BoardMcpStatus mcp;
  private final NotificationProblems notifications;
  private final MatrixDeviceSettings devices;
  private final PromptWarnings prompts;

  @GetMapping("/r/{id}/problems")
  ModelAndView problems(@PathVariable String id, HttpSession session) throws IOException {
    if (!startup.ready()) {
      return new ModelAndView("redirect:/setup");
    }
    final BoardBaseDbo board = findBoard(id);
    final Status status = mcp.cached(board);
    final boolean disabled = settings.knowledgeDisabled(board);
    final Result current = disabled ? null : instructions.latest(board);
    return ticketReport(new ModelAndView("board/problems"), board, session)
        .addObject("knowledgeDisabled", disabled)
        .addObject("compatibility", current)
        .addObject("migration", MigrationSelection.find(session, current).orElse(null))
        .addObject("checks", history.forJob(board, BoardJob.COMPATIBILITY).list())
        .addObject("mcpProblem", status.result().state() == State.CURRENT ? null : status)
        .addObject("branchProblems", readiness.problems(board))
        .addObject("notificationProblems", notifications.list(id))
        .addObject("matrixRooms", matrixRooms(id))
        .addObject("deploymentProblem", deployments.latestFailure(board).orElse(null))
        .addObject("hookProblems", hooks.list(board));
  }

  @PostMapping("/r/{id}/problems/prompts/{key}")
  String prompt(@PathVariable String id, @PathVariable UUID key, @RequestParam String action,
      @RequestParam(defaultValue = "") String settingsToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Problems.");
    final BoardBaseDbo board = findBoard(id);
    final PromptWarningDbo item = prompts.list(board).stream()
        .filter(row -> row.key().equals(key)).findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
    switch (action) {
      case "ignore" -> prompts.ignore(board, item);
      case "warmup" -> {
        settings.disableWarmup(board);
        redirect.addFlashAttribute("promptNotice", "Warmup off. Indexing unchanged.");
      }
      case "ask" -> {
        redirect.addFlashAttribute("promptReview", item.investigation());
        return "redirect:/r/{id}/investigations/" + UUID.randomUUID() + "?draft=true";
      }
      case "manual" -> {
        if (!item.categories().isBlank()) {
          redirect.addAttribute("category", item.categories().split(", ")[0]);
          redirect.addFlashAttribute("knowledgeNotice", "Review categories from the oversized "
              + "submission: " + item.categories());
        }
        return "redirect:/r/{id}/knowledge/categories";
      }
      default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    scans.request(board);
    return "redirect:/r/{id}/problems#ticket-problems";
  }

  @PostMapping("/r/{id}/problems/check")
  String check(@PathVariable String id, HttpSession session,
      @RequestParam(name = "settingsToken", defaultValue = "") String token,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen Problems to check tickets and knowledge.");
    if (!scans.request(findBoard(id))) {
      redirect.addFlashAttribute("checkPaused", true);
    }
    return "redirect:/r/{id}/problems#ticket-problems";
  }

  @GetMapping("/r/{id}/problems/results")
  ModelAndView results(@PathVariable String id, HttpSession session, HttpServletResponse response)
      throws IOException {
    final BoardBaseDbo board = findBoard(id);
    if (scans.running(board)) {
      response.setStatus(HttpServletResponse.SC_NO_CONTENT);
      return null;
    }
    return ticketReport(new ModelAndView("board/problems :: ticketProblems"), board, session);
  }

  private ModelAndView ticketReport(ModelAndView page, BoardBaseDbo board, HttpSession session) {
    final boolean running = scans.running(board);
    final Report report = cache.report(board);
    try {
      page.addObject("promptWarnings", prompts.list(board));
      page.addObject("knowledgeDisabled", settings.knowledgeDisabled(board));
    } catch (final IOException unavailable) {
      page.addObject("promptUnavailable", true);
    }
    return page.addObject("board", board)
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("scanning", running)
        .addObject("manualProblems", settings.manualProblems(board))
        .addObject("intervals", settings.cacheLifetimes())
        .addObject("problemCheck", report)
        .addObject("checkedAt", report.finished().orElse(null));
  }

  private BoardBaseDbo findBoard(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  private Map<View, List<String>> matrixRooms(String id) {
    final Map<View, List<String>> rooms = new LinkedHashMap<>();
    try {
      for (final View view : notifications.blockedMatrixRooms(id)) {
        rooms.put(view, devices.review(id, view).blockers());
      }
    } catch (final IOException | IllegalArgumentException unavailable) {
      // The general notification problem and settings link remain available.
    }
    return rooms;
  }

  @PostMapping("/r/{id}/problems/check-branches")
  String checkBranches(@PathVariable String id, HttpSession session,
      @RequestParam(name = "settingsToken", defaultValue = "") String token,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen Problems to check the branches.");
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = findBoard(id);
    readiness.refresh(board).ifPresent(source ->
        redirect.addFlashAttribute("checkedCommit", source.commit()));
    return "redirect:/r/{id}/problems";
  }
}

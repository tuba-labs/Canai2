package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamAssignment;
import org.tubalabs.canai.app.dream.DreamEdit;
import org.tubalabs.canai.app.dream.DreamMaintenance;
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.app.dream.DreamRequest;
import org.tubalabs.canai.app.dream.DreamRequest.Range;
import org.tubalabs.canai.app.dream.DreamReviewDbo.Dismissal;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.dream.RegressionDecisions;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.memories.CategoryRequiredException;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.DreamUpdate;

@Controller
@RequestMapping("/r/{id}/dreams")
@RequiredArgsConstructor
class DreamController {
  private final BoardBaseService boards;
  private final DreamReports dreams;
  private final DreamMaintenance maintenance;
  private final RegressionDecisions regressions;
  private final RestartAdmission admission;

  @GetMapping
  String history() {
    // Browsers carry the original fragment through this redirect, including old review IDs.
    return "redirect:/r/{id}/knowledge/proposals";
  }

  @PostMapping("/run")
  String run(@PathVariable String id, @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(defaultValue = "false") boolean all,
      @RequestParam MultiValueMap<String, String> fields,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Dreaming.");
    final BoardBaseDbo board = board(id);
    try {
      final Optional<TicketId> ticket = all ? Optional.of(maintenance.reviewAll(board))
          : maintenance.runNow(board, request(fields));
      if (ticket.isPresent()) {
        return "redirect:/r/{id}/tickets/" + ticket.get().value();
      }
      redirect.addFlashAttribute("runNotice", "No matching changes. No AI tokens used.");
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("runError", e.getMessage());
      redirect.addFlashAttribute("runField", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException | RuntimeException e) {
      redirect.addFlashAttribute("runError", "Could not confirm the Dreaming ticket. "
          + "Check the board and testing branch before trying again.");
    }
    redirect.addFlashAttribute("requestedJobs", fields.getOrDefault("jobs", List.of()));
    redirect.addFlashAttribute("requestedCategories", fields.getOrDefault("categories", List.of()));
    redirect.addFlashAttribute("requestedAll", fields.containsKey("allCategories"));
    redirect.addFlashAttribute("requestedRange", value(fields, "range"));
    redirect.addFlashAttribute("requestedDate", value(fields, "since"));
    return "redirect:/r/{id}/settings#dreaming";
  }

  private static DreamRequest request(MultiValueMap<String, String> fields) {
    if (!fields.containsKey("range") && !fields.containsKey("jobs")) {
      // Legacy full review form.
      return new DreamRequest(EnumSet.allOf(DreamAssignment.class), Set.of(), Range.ALL,
          Optional.empty());
    }
    final Set<DreamAssignment> jobs = EnumSet.noneOf(DreamAssignment.class);
    fields.getOrDefault("jobs", List.of()).forEach(job -> jobs.add(DreamAssignment.valueOf(job)));
    final Set<String> categories = Set.copyOf(fields.getOrDefault("categories", List.of()));
    final boolean all = fields.containsKey("allCategories");
    if (!all && categories.isEmpty()) {
      throw new InvalidSetting("allCategories", "Choose at least one category.");
    }
    final Range range = Range.valueOf(value(fields, "range"));
    try {
      return new DreamRequest(jobs, all ? Set.of() : categories, range,
          range == Range.DATE ? Optional.of(LocalDate.parse(value(fields, "since")))
              : Optional.empty());
    } catch (final DateTimeParseException e) {
      throw new InvalidSetting("since", "Choose a valid start date.", e);
    }
  }

  @PostMapping("/{run}/{review}/rewrite")
  @ResponseBody
  DreamUpdate rewrite(@PathVariable String id, @PathVariable UUID run, @PathVariable UUID review,
      @RequestParam String settingsToken, @RequestParam String summary,
      @RequestParam String content, @RequestParam(defaultValue = "") String guidance,
      HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Dreaming.");
    final BoardBaseDbo board = board(id);
    try (final Permit permit = admission.interactive(Operation.DREAM_UPDATE, board)) {
      return regressions.preview(board, run, review, summary, content, guidance);
    }
  }

  @PostMapping("/{run}/{review}")
  ModelAndView review(@PathVariable String id, @PathVariable UUID run, @PathVariable UUID review,
      @RequestHeader(name = "X-Canai-Form", defaultValue = "") String guarded,
      @RequestParam(defaultValue = "") String settingsToken, @RequestParam Choice choice,
      @RequestParam(defaultValue = "") String publicSummary,
      @RequestParam MultiValueMap<String, String> fields,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Dreaming.");
    final BoardBaseDbo board = board(id);
    try {
      switch (choice) {
        case INVESTIGATE -> {
          dreams.investigation(board, run, review);
          return new ModelAndView("redirect:/r/{id}/investigations/" + UUID.randomUUID()
              + "?draft=true&dreamRun=" + run + "&dreamReview=" + review);
        }
        case UPDATE_KNOWLEDGE -> {
          try (final Permit permit = admission.interactive(Operation.DREAM_UPDATE, board)) {
            regressions.resolve(board, run, review, State.UPDATE_KNOWLEDGE, Optional.empty());
          }
        }
        case FIX_REGRESSION ->
            regressions.resolve(board, run, review, State.FIX_REGRESSION, Optional.empty());
        case DISMISS -> regressions.resolve(board, run, review, State.DISMISSED,
            Optional.of(dismissal(fields)));
        default -> dreams.edit(board, run, review, new DreamEdit(
            choice == Choice.PUBLISH ? DreamEdit.Action.ACCEPT : DreamEdit.Action.valueOf(
                choice.name()), value(fields, "revision"),
            value(fields, choice == Choice.RENAME ? "newName" : "destination"),
            value(fields, "summary"), fields.getFirst("content"),
            choice == Choice.PUBLISH ? Optional.of(publicSummary) : Optional.empty(),
            value(fields, "instructions")));
      }
    } catch (final NoSuchElementException e) {
      if ("1".equals(guarded)) {
        return FormError.fragment(HttpStatus.NOT_FOUND, "Unknown finding. Refresh Knowledge.");
      }
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown finding.", e);
    } catch (final CategoryRequiredException | IllegalArgumentException e) {
      if ("1".equals(guarded) || choice == Choice.DISMISS) {
        return e instanceof IllegalArgumentException invalid ? FormError.invalid(invalid)
            : FormError.fragment(HttpStatus.BAD_REQUEST, e.getMessage());
      }
      redirect.addFlashAttribute("runError", e.getMessage());
      return new ModelAndView("redirect:/r/{id}/knowledge/proposals#review-" + review);
    } catch (final IllegalStateException e) {
      if ("1".equals(guarded)) {
        return FormError.fragment(HttpStatus.CONFLICT, "Refresh Knowledge history.");
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh Knowledge history.", e);
    }
    final DreamReports.Report result = dreams.report(board, run);
    if (fields.containsKey("advance") && !result.groups().isEmpty()) {
      return new ModelAndView("redirect:/r/{id}/knowledge/proposals#run-" + run);
    }
    final boolean decided = result.history().stream().anyMatch(row -> row.id().equals(review));
    return new ModelAndView("redirect:/r/{id}/knowledge/"
        + (decided ? "history" : "proposals") + "#review-" + review);
  }

  private static String value(MultiValueMap<String, String> fields, String key) {
    return Optional.ofNullable(fields.getFirst(key)).orElse("");
  }

  private static Dismissal dismissal(MultiValueMap<String, String> fields) {
    if (fields.keySet().equals(Set.of("settingsToken", "choice", "reason"))
        && fields.values().stream().allMatch(values -> values.size() == 1)) {
      for (final Dismissal reason : Dismissal.values()) {
        if (reason.name().equals(fields.getFirst("reason"))) {
          return reason;
        }
      }
    }
    throw new InvalidSetting("reason", "Select one dismissal reason.");
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  enum Choice {
    ACCEPT, LESSON, PUBLISH, REJECT, MOVE, RENAME, MERGE, ACCEPT_ALL, REJECT_ALL, INVESTIGATE,
    UPDATE_KNOWLEDGE, FIX_REGRESSION, DISMISS
  }
}

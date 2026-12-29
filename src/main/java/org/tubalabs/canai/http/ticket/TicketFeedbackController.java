package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.file.Path;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval.Decision;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval.Review;
import org.tubalabs.canai.app.ticket.execution.YoloApproval;
import org.tubalabs.canai.board.ticket.InvalidFeedbackField;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.persistence.AiTestReview;
import org.tubalabs.canai.board.ticket.persistence.MergeRework;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/tickets/{ticketId}")
@RequiredArgsConstructor
@Slf4j
class TicketFeedbackController {

  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardHookSettings hooks;
  private final StartupChecks startup;
  private final MaintenanceApproval approvals;
  private final YoloApproval yolo;

  @PostMapping("/yolo/ready")
  String readyYolo(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam boolean planning,
      @RequestParam(defaultValue = "false") boolean leaveWorkOpen,
      @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = requireYolo(id, session, ticketToken);
    return change(id, ticketId, "", "YOLO ticket queued.", redirect,
        (store, key) -> yolo.ready(board, store, key, version, planning, leaveWorkOpen));
  }

  @PostMapping("/yolo/review")
  String reviewYolo(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam(defaultValue = "false") boolean leaveWorkOpen,
      @RequestParam long version, @RequestParam UUID round, @RequestParam String digest,
      @RequestParam Decision decision, @RequestParam(defaultValue = "") String feedback,
      @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    final BoardBaseDbo board = requireYolo(id, session, ticketToken);
    return change(id, ticketId, "", "YOLO decision saved.", redirect,
        (store, key) -> yolo.decide(board, store, key, version, round, digest, decision, feedback,
            leaveWorkOpen));
  }

  @PostMapping("/yolo/accept")
  String acceptYolo(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam int responseVersion,
      @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    requireYolo(id, session, ticketToken);
    return change(id, ticketId, "", "YOLO ticket approved and archived locally.", redirect,
        (store, key) -> {
          if (store.metadata(key).type() != TicketType.YOLO) {
            throw new IllegalArgumentException("Expected a YOLO ticket.");
          }
          TestResolution.ACCEPT.queue(store, key, version, responseVersion);
        }, true, Optional.empty());
  }

  private BoardBaseDbo requireYolo(String id, HttpSession session, String token)
      throws IOException {
    FormToken.require(session, token, "Reopen this YOLO ticket.");
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }

  @PostMapping("/maintenance/review")
  String review(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam UUID round, @RequestParam String digest,
      @RequestParam Decision decision, @RequestParam(defaultValue = "") String feedback,
      @RequestParam(defaultValue = "false") boolean destructive,
      @RequestParam(defaultValue = "false") boolean administrator,
      @RequestParam(defaultValue = "") String ticketToken,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reopen the maintenance plan.");
    final Review review = new Review(version, round, digest, decision, feedback,
        destructive, administrator);
    final BoardBaseDbo board = boards.find(id).orElseThrow();
    final Path source = boards.sourceCheckoutDirectory(board);
    return change(id, ticketId, "", "Maintenance decision saved.", redirect,
        (store, key) -> approvals.decide(store, key, source, review));
  }

  @PostMapping("/feature/accept")
  String acceptFeature(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam int responseVersion,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Review the current feature report.");
    return change(id, ticketId, "", "Feature report accepted and archived.", redirect,
        (store, key) -> {
          if (store.metadata(key).type() != TicketType.TEST_FEATURE) {
            throw new IllegalArgumentException("Expected a Test feature ticket.");
          }
          TestResolution.ACCEPT.queue(store, key, version, responseVersion);
        });
  }

  @PostMapping("/review/accept")
  String acceptReview(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam int responseVersion,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Review the current implementation.");
    return change(id, ticketId, "", "Review accepted and archived.", redirect,
        (store, key) -> {
          if (!store.reviewOnly(key, responseVersion)) {
            throw new IllegalArgumentException("Expected a review without source changes.");
          }
          TestResolution.ACCEPT.queue(store, key, version, responseVersion);
        });
  }

  @PostMapping("/health/accept")
  String acceptHealth(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam int responseVersion,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Review the current Code health results.");
    return change(id, ticketId, "", "Code health accepted and archived.", redirect,
        (store, key) -> {
          if (store.metadata(key).health().filter(state -> state.noChanges()).isEmpty()) {
            throw new IllegalArgumentException("Expected Code health without source changes.");
          }
          TestResolution.ACCEPT.queue(store, key, version, responseVersion);
        });
  }

  @PostMapping("/maintenance/accept")
  String accept(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam int responseVersion,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Review the current maintenance results.");
    return change(id, ticketId, "", "Maintenance accepted and archived.", redirect,
        (store, key) -> {
          if (store.metadata(key).maintenance().isEmpty()) {
            throw new IllegalArgumentException("Expected a maintenance ticket.");
          }
          TestResolution.ACCEPT.queue(store, key, version, responseVersion);
        });
  }

  @PostMapping("/input/{roundId}/questions/{questionId}")
  String answer(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("roundId") String roundId, @PathVariable("questionId") String questionId,
      @RequestParam("version") long version,
      @RequestParam(name = "answer", defaultValue = "") String answer,
      @RequestParam(name = "comment", defaultValue = "") String comment,
      @RequestParam(name = "skip", defaultValue = "false") boolean skip,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> files,
      @RequestParam(name = "attachmentIds", required = false) String[] attachmentIds,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before answering.");
    final String text = skip ? InputQuestion.SKIPPED : answer;
    final FeedbackDraft draft = new FeedbackDraft("answer-" + roundId + "-" + questionId,
        version, Map.of("answer", answer, "comment", comment), files);
    return change(id, ticketId, "#ticket-input", "Answer saved.", redirect,
        (store, key) -> store.input().saveAnswer(key, version, TicketFields.uuid(roundId),
            new Answer(TicketFields.uuid(questionId), text, comment, userId(user),
                TicketRegistrationChildren.uploads(files, attachmentIds), skip)),
        false, Optional.of(draft));
  }

  @PostMapping("/goals/first")
  String firstGoal(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam int responseVersion, @RequestParam String goal,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before adding a testable goal.");
    return change(id, ticketId, "#testable-goals", "Testable goal added.", redirect,
        (store, key) -> store.goals().addFirstTestGoal(key, responseVersion, userId(user), goal),
        false, Optional.of(new FeedbackDraft("first-goal", responseVersion,
            Map.of("goal", goal), false)));
  }

  @PostMapping("/goals/{goalId}/verdict")
  String verdict(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("goalId") String goalId,
      @RequestParam("responseVersion") int responseVersion, @RequestParam("result") String result,
      @RequestParam(name = "comment", defaultValue = "") String comment,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> files,
      @RequestParam(name = "attachmentIds", required = false) String[] attachmentIds,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before recording a result.");
    final FeedbackDraft draft = new FeedbackDraft("goal-" + goalId, responseVersion,
        Map.of("comment", comment, "result", result), files);
    return change(id, ticketId, "#testable-goals", "Test result saved.",
        redirect, (store, key) -> store.testResponses().record(key, TicketFields.uuid(goalId),
            responseVersion, userId(user), verdict(result), comment,
            TicketRegistrationChildren.uploads(files, attachmentIds)), false, Optional.of(draft));
  }

  @PostMapping("/failed-test/{decision:fix|revert}")
  String resolve(@PathVariable String id, @PathVariable String ticketId,
      @PathVariable String decision, @RequestParam long version, @RequestParam int responseVersion,
      @RequestParam(defaultValue = "") String replacement,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before resolving a failed test.");
    final TestResolution resolution = "fix".equals(decision)
        ? TestResolution.FIX : TestResolution.REVERT;
    return change(id, ticketId, "", "Ticket queued.", redirect,
        (store, key) -> resolution.queue(store, key, version, responseVersion,
            Optional.of(replacement.strip()).filter(value -> !value.isEmpty()).map(TicketId::new)));
  }

  @PostMapping("/comments")
  String comment(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @RequestParam("version") long version,
      @RequestParam(name = "comment", defaultValue = "") String comment,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> files,
      @RequestParam(name = "attachmentIds", required = false) String[] attachmentIds,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before commenting.");
    return change(id, ticketId, "#ticket-comments", "Comment saved.", redirect,
        (store, key) -> store.addHumanComment(key, version, userId(user), comment,
            TicketRegistrationChildren.uploads(files, attachmentIds)), false,
        Optional.of(new FeedbackDraft("comment", version, Map.of("comment", comment), files)));
  }

  @PostMapping("/invalid-reply/{exchangeId}/correct")
  String correctReply(@PathVariable String id, @PathVariable String ticketId,
      @PathVariable UUID exchangeId, @RequestParam long version,
      @RequestParam(defaultValue = "") String guidance,
      @RequestParam(defaultValue = "") String recoveryConfirmation,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reload the ticket before correcting the reply.");
    return change(id, ticketId, "#invalid-reply", "Reply correction queued.", redirect,
        (store, key) -> store.retryInvalidReply(key, version, exchangeId, recoveryConfirmation,
            Optional.of(guidance)), false, Optional.of(new FeedbackDraft("correct-" + exchangeId,
                version, Map.of("guidance", guidance), false)));
  }

  @PostMapping("/invalid-reply/{exchangeId}/{decision:retry|archive}")
  String failedReply(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("exchangeId") String exchange, @PathVariable("decision") String decision,
      @RequestParam(defaultValue = "") String instructions,
      @RequestParam(defaultValue = "") String recoveryConfirmation,
      @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before resolving the invalid reply.");
    if ("retry".equals(decision)) {
      if (!instructions.isBlank()) {
        return retryImplementation(id, ticketId, "#invalid-reply", version, exchange,
            recoveryConfirmation, instructions, redirect);
      }
      return change(id, ticketId, "#invalid-reply", "Retry queued.", redirect,
          (store, key) -> store.retryInvalidReply(key, version, TicketFields.uuid(exchange),
            recoveryConfirmation));
    }
    return change(id, ticketId, "#invalid-reply", "Ticket moved to history.", redirect,
        (store, key) -> store.archiveInvalidReply(key, version, TicketFields.uuid(exchange)));
  }

  @PostMapping("/ai-tests/{choice}")
  String decideTests(@PathVariable String id, @PathVariable String ticketId,
      @PathVariable String choice, @RequestParam long version, @RequestParam String source,
      @RequestParam String exchange, @RequestParam String childrenRevision,
      @RequestParam(defaultValue = "") String ticketToken,
      @RequestParam(defaultValue = "") String comment,
      @RequestParam(defaultValue = "false") boolean confirmed,
      HttpServletRequest request, HttpSession session, Principal user, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, ticketToken, "Reload the ticket before reviewing AI tests.");
    return change(id, ticketId, "", "Decision saved.", redirect, (store, key) -> {
      final AiTestReview review = new AiTestReview(version, childrenRevision,
          TicketFields.uuid(exchange), source, userId(user), comment);
      switch (choice) {
        case "merge" -> store.confirmManualTest(key, review, confirmed);
        case "revise" -> store.reviseImplementation(key, review,
            new AiTestReview.Revision(request.getParameter("description"),
                TicketRegistrationChildren.goals(request.getParameterValues("goals"),
                    request.getParameterValues("goalIds"))));
        default -> throw new IllegalArgumentException("Unknown AI test decision.");
      }
    });
  }

  @PostMapping("/subtasks")
  String decideSubtask(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam long version, @RequestParam UUID blocker,
      @RequestParam SubtaskWorkflow.Decision decision,
      @RequestParam(defaultValue = "0") int retries,
      @RequestParam(defaultValue = "") String ticketToken, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, ticketToken, "Reload the ticket before deciding.");
    return change(id, ticketId, "#subtasks-report", "Decision saved.", redirect,
        (store, key) -> store.decideSubtask(key, version, blocker, decision, retries));
  }

  @PostMapping("/cancel")
  String cancel(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @RequestParam("version") long version, @RequestParam("blocker") String blocker,
      @RequestParam(defaultValue = "") String comment,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before canceling.");
    return change(id, ticketId, "#ticket-cancellation", "Cancellation queued.", redirect,
        (store, key) -> {
          if (store.metadata(key).maintenance().isPresent()) {
            approvals.cancel(store, key, version, TicketFields.uuid(blocker));
          } else {
            store.cancellations().request(key, version, TicketFields.uuid(blocker), userId(user),
                comment);
          }
        });
  }

  @PostMapping("/execution-error/{exchangeId}/repair")
  String repair(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("exchangeId") String exchange, @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before requesting a repair.");
    return change(id, ticketId, "#ticket-repair", "Repair requested.", redirect,
        (store, key) -> store.repairs().queue(key, version, TicketFields.uuid(exchange),
            () -> hooks.buildVerifier(boards.find(id).orElseThrow()).isPresent()));
  }

  @PostMapping("/execution-error/{exchangeId}/rework")
  String rework(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("exchangeId") String exchange, @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before requesting rework.");
    return change(id, ticketId, "", "Implementation queued against the latest testing commit.",
        redirect, (store, key) -> new MergeRework(store)
            .queue(key, version, TicketFields.uuid(exchange)));
  }

  @PostMapping("/execution-error/{exchangeId}/retry")
  String retryExecution(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @RequestParam(defaultValue = "") String instructions,
      @RequestParam(defaultValue = "") String recoveryConfirmation,
      @PathVariable("exchangeId") String exchange, @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before retrying.");
    if (!instructions.isBlank()) {
      return retryImplementation(id, ticketId, "#execution-error", version, exchange,
          recoveryConfirmation, instructions, redirect);
    }
    return change(id, ticketId, "#execution-error", "Retry queued.", redirect,
        (store, key) -> store.retryExecution(key, version, TicketFields.uuid(exchange),
            recoveryConfirmation));
  }

  private String retryImplementation(String id, String ticketId, String anchor, long version,
      String exchange, String confirmation, String instructions, RedirectAttributes redirect)
      throws IOException {
    return change(id, ticketId, anchor, "Implementation retry queued.", redirect,
        (store, key) -> store.retryImplementation(key, version, TicketFields.uuid(exchange),
            confirmation, instructions), false, Optional.of(new FeedbackDraft("retry-" + exchange,
                version, Map.of("instructions", instructions), false)));
  }

  @PostMapping("/cancel/retry")
  String retryCancellation(@PathVariable("id") String id,
      @PathVariable("ticketId") String ticketId, @RequestParam("version") long version,
      @RequestParam("exchange") String exchange,
      @RequestParam(defaultValue = "") String recoveryConfirmation,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before retrying cleanup.");
    return change(id, ticketId, "#ticket-cancellation", "Cleanup retry queued.", redirect,
        (store, key) -> store.cancellations().retry(key, version, TicketFields.uuid(exchange),
            recoveryConfirmation));
  }

  private String change(String id, String ticketId, String anchor, String message,
      RedirectAttributes redirect, BiConsumer<TicketGitRepoStorage, TicketId> operation)
      throws IOException {
    return change(id, ticketId, anchor, message, redirect, operation, false, Optional.empty());
  }

  private String change(String id, String ticketId, String anchor, String message,
      RedirectAttributes redirect, BiConsumer<TicketGitRepoStorage, TicketId> operation,
      boolean deleted, Optional<FeedbackDraft> draft) throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final TicketId key = TicketController.parseTicketId(ticketId);
    try {
      operation.accept(tickets.forBoard(boards.find(id).orElseThrow(
          () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"))), key);
      redirect.addFlashAttribute("ticketFeedbackSaved", message);
      return deleted ? "redirect:/r/{id}/" : "redirect:/r/{id}/tickets/{ticketId}" + anchor;
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket or item", e);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError", "The ticket changed. Review its current state.");
    } catch (final InvalidFeedbackField e) {
      redirect.addFlashAttribute("feedbackField", e.getField());
      redirect.addFlashAttribute("ticketActionError", e.getMessage());
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("ticketActionError", e.getMessage());
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not save feedback for ticket {} on board {}", key, id, e);
      redirect.addFlashAttribute("ticketActionError", "Could not save your change. See Problems.");
    }
    draft.ifPresent(value -> redirect.addFlashAttribute("feedbackDraft", value));
    return "redirect:/r/{id}/tickets/{ticketId}";
  }

  private static String userId(Principal user) {
    return user == null ? "Local user" : user.getName();
  }

  private static TestResult verdict(String result) {
    return switch (result) {
      case "PASSED" -> TestResult.PASSED;
      case "FAILED" -> TestResult.FAILED;
      default -> throw new IllegalArgumentException("Choose Yes or No.");
    };
  }
}

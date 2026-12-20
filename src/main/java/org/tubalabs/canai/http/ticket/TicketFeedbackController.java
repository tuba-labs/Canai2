package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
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
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.persistence.MergeRework;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/tickets/{ticketId}")
@RequiredArgsConstructor
@Slf4j
class TicketFeedbackController {
  private static final String SKIPPED_ANSWER = "Use your best judgement.";

  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;

  @PostMapping("/input/{roundId}/questions/{questionId}")
  String answer(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("roundId") String roundId, @PathVariable("questionId") String questionId,
      @RequestParam("version") long version,
      @RequestParam(name = "answer", defaultValue = "") String answer,
      @RequestParam(name = "skip", defaultValue = "false") boolean skip,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> files,
      @RequestParam(name = "attachmentIds", required = false) String[] attachmentIds,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before answering.");
    final String text = skip ? SKIPPED_ANSWER : answer;
    return change(id, ticketId, "#ticket-input", "Answer saved.",
        redirect, (store, key) -> store.input().saveAnswer(key, version, TicketFields.uuid(roundId),
            new Answer(TicketFields.uuid(questionId), text, userId(user),
                TicketRegistrationChildren.uploads(files, attachmentIds))));
  }

  @PostMapping("/goals/first")
  String firstGoal(@PathVariable String id, @PathVariable String ticketId,
      @RequestParam int responseVersion, @RequestParam String goal,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before adding a testable goal.");
    return change(id, ticketId, "#testable-goals", "Testable goal added.", redirect,
        (store, key) -> store.goals().addFirstTestGoal(key, responseVersion, userId(user), goal));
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
    return change(id, ticketId, "#testable-goals", "Test result saved.",
        redirect, (store, key) -> store.testResponses().record(key, TicketFields.uuid(goalId),
            responseVersion, userId(user), verdict(result), comment,
            TicketRegistrationChildren.uploads(files, attachmentIds)));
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
            TicketRegistrationChildren.uploads(files, attachmentIds)));
  }

  @PostMapping("/invalid-reply/{exchangeId}/{decision:retry|archive}")
  String failedReply(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("exchangeId") String exchange, @PathVariable("decision") String decision,
      @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before resolving the invalid reply.");
    if ("retry".equals(decision)) {
      return change(id, ticketId, "#invalid-reply", "Retry queued.", redirect,
          (store, key) -> store.retryInvalidReply(key, version, TicketFields.uuid(exchange)));
    }
    return change(id, ticketId, "#invalid-reply", "Ticket moved to history.", redirect,
        (store, key) -> store.archiveInvalidReply(key, version, TicketFields.uuid(exchange)));
  }

  @PostMapping("/cancel")
  String cancel(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @RequestParam("version") long version, @RequestParam("blocker") String blocker,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      Principal user, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before canceling.");
    return change(id, ticketId, "#ticket-cancellation", "Cancellation queued.", redirect,
        (store, key) -> store.cancellations()
            .request(key, version, TicketFields.uuid(blocker), userId(user)));
  }

  @PostMapping("/execution-error/{exchangeId}/repair")
  String repair(@PathVariable("id") String id, @PathVariable("ticketId") String ticketId,
      @PathVariable("exchangeId") String exchange, @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before requesting a repair.");
    return change(id, ticketId, "#ticket-repair", "Repair requested.", redirect,
        (store, key) -> store.repairs().queue(key, version, TicketFields.uuid(exchange)));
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
      @PathVariable("exchangeId") String exchange, @RequestParam("version") long version,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before retrying.");
    return change(id, ticketId, "#execution-error", "Retry queued.", redirect,
        (store, key) -> store.retryExecution(key, version, TicketFields.uuid(exchange)));
  }

  @PostMapping("/cancel/retry")
  String retryCancellation(@PathVariable("id") String id,
      @PathVariable("ticketId") String ticketId, @RequestParam("version") long version,
      @RequestParam("exchange") String exchange,
      @RequestParam(name = "ticketToken", defaultValue = "") String token, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reload the ticket before retrying cleanup.");
    return change(id, ticketId, "#ticket-cancellation", "Cleanup retry queued.", redirect,
        (store, key) -> store.cancellations().retry(key, version, TicketFields.uuid(exchange)));
  }

  private String change(String id, String ticketId, String anchor, String message,
      RedirectAttributes redirect, BiConsumer<TicketGitRepoStorage, TicketId> operation)
      throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final TicketId key = TicketController.parseTicketId(ticketId);
    try {
      operation.accept(tickets.forBoard(boards.find(id).orElseThrow(
          () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"))), key);
      redirect.addFlashAttribute("ticketFeedbackSaved", message);
      return "redirect:/r/{id}/tickets/{ticketId}" + anchor;
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown ticket or item", e);
    } catch (final TicketOptimisticLockingException e) {
      redirect.addFlashAttribute("ticketActionError", "The ticket changed. Review its current state.");
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("ticketActionError", e.getMessage());
    } catch (final IOException | TicketStorageException e) {
      log.error("Could not save feedback for ticket {} on board {}", key, id, e);
      redirect.addFlashAttribute("ticketActionError", "Could not save your change. See Problems.");
    }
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

package org.tubalabs.canai.http;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;

/** The next action and its status as shown on the board and on the ticket. */
public record TicketAttentionView(String type, String reason, String tone, String anchor,
                                  String action, boolean ready, Optional<UUID> cancelReference,
                                  Optional<UUID> cleanupExchange, String preview,
                                  Optional<Long> retryCount) {
  static Optional<TicketAttentionView> onBoard(TicketGitRepoStorage store, TicketMetadata ticket) {
    return read(store, ticket, false);
  }

  public static Optional<TicketAttentionView> read(TicketGitRepoStorage store,
      TicketMetadata ticket) {
    return read(store, ticket, true);
  }

  private static Optional<TicketAttentionView> read(TicketGitRepoStorage store,
      TicketMetadata ticket, boolean showQueuedCleanup) {
    final Optional<TicketCancellationDbo> cancellation = store.cancellations().current(ticket.id());
    if (cancellation.isPresent()) {
      return cancellation.filter(job -> job.failed() || showQueuedCleanup
          && job.state() == State.QUEUED)
          .map(job -> cancellation(store, job, ticket));
    }
    return store.blocker(ticket.id()).map(blocker -> describe(store, ticket, blocker));
  }

  private static TicketAttentionView describe(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketBlocker blocker) {
    if (blocker.kind() == TicketBlocker.Kind.AI_TESTS) {
      return new TicketAttentionView("Implementation", "AI tests failed", "error",
          "ai-tests-failed", "Review failures", false, Optional.of(blocker.reference()),
          Optional.empty(), "", Optional.empty());
    }
    if (blocker.kind() == TicketBlocker.Kind.INTERVIEW) {
      final List<TicketInputQuestionDbo> questions =
          store.inputQuestions().list(ticket.id(), blocker.reference());
      final long answered = questions.stream().filter(question -> question.answer().isPresent())
          .count();
      final boolean ready = ticket.ready();
      final String preview = answered == 0 && questions.size() == 1
          ? questions.getFirst().question() : "";
      if (store.input().current(ticket.id()).filter(item -> item.yoloReview()).isPresent()) {
        return new TicketAttentionView("YOLO", "Approval required", "waiting",
            "ticket-input", "Review plan", false, Optional.empty(), Optional.empty(), "",
            Optional.empty());
      }
      if (ticket.maintenance().isPresent() && store.input().current(ticket.id())
          .filter(item -> item.maintenanceReview()).isPresent()) {
        return new TicketAttentionView("Maintenance", "Approval required", "waiting",
            "ticket-input", "Review plan", false, Optional.of(blocker.reference()),
            Optional.empty(), "", Optional.empty());
      }
      return new TicketAttentionView(type(ticket, "Interview"),
          "Questions (" + answered + "/" + questions.size() + ")", ready ? "ready" : "waiting",
          "ticket-input", ready ? "Review answers" : "Answer", ready,
          Optional.of(blocker.reference()), Optional.empty(), preview, Optional.empty());
    }
    final boolean invalid = blocker.kind() == TicketBlocker.Kind.INVALID_REPLY;
    final boolean ready = ticket.ready();
    final Optional<SubtaskProgressDbo> subtask = ticket.type() == TicketType.SEQUENTIAL && !invalid
        ? Optional.of(store.subtasks().progress(ticket.id()))
            .filter(state -> state.failure().filter(blocker.reference()::equals).isPresent())
        : Optional.empty();
    final String reason = invalid ? "Invalid AI reply" : store.prompts()
        .workFailure(ticket.id(), blocker.reference()).map(failure -> switch (failure.kind()) {
          case AGENT -> subtask.isPresent() ? "Subtask failed" : "Agent reported a failure";
          case BUILD_CONFLICT -> "Build conflict";
          case MERGE_RETRIES_EXHAUSTED -> "Automatic merge retries exhausted";
          case VERIFICATION -> new TicketDiagnostics(store)
              .read(ticket.id(), failure.id(), ticket.ticketSubState().orElseThrow())
              .filter(item -> item.origin() == Origin.GIT && item.resultRevision().isPresent()
                  && item.stage() == TicketStatus.RUNNING.substate().MERGING)
              .map(item -> "Merge verified. Publication needs attention")
              .orElse("Git verification or publication failed");
        }).orElse("Execution failed");
    return new TicketAttentionView(type(ticket, "Processing"),
        reason, ready ? "ready" : "error",
        invalid ? "invalid-reply" : "execution-error", invalid ? "Inspect reply" : "Inspect error",
        ready, Optional.of(blocker.reference()), Optional.empty(), "",
        subtask.map(state -> state.attempts() - 1L).or(() -> retries(store, ticket)));
  }

  private static Optional<Long> retries(TicketGitRepoStorage store, TicketMetadata ticket) {
    try {
      return Optional.of(store.currentStepRetryCount(ticket.id()));
    } catch (final TicketDataException unavailable) {
      // Keep the current failure actionable if older retry history is unreadable.
      return Optional.empty();
    }
  }

  private static TicketAttentionView cancellation(TicketGitRepoStorage store,
      TicketCancellationDbo job, TicketMetadata ticket) {
    final boolean ready = ticket.ready();
    final String reason = switch (job.state()) {
      case QUEUED -> "Cleanup queued";
      case INVALID_REPLY -> "Invalid AI reply";
      default -> "Cleanup failed";
    };
    return new TicketAttentionView("Cancellation", reason, ready ? "ready" : "error",
        "ticket-cancellation", ready ? "View cleanup" : "Inspect cleanup",
        ready, Optional.empty(), job.exchange(), "",
        job.failed() ? retries(store, ticket) : Optional.empty());
  }

  static TicketAttentionView dependency(TicketMetadata ticket) {
    return new TicketAttentionView(type(ticket, "Processing"), "Prerequisite needs attention",
        "waiting", "ticket-dependencies", "Review dependency", false, Optional.empty(),
        Optional.empty(), "", Optional.empty());
  }

  public static TicketAttentionView unreadable(TicketMetadata ticket) {
    return new TicketAttentionView(type(ticket, "Processing"), "Cannot read ticket", "error",
        "ticket-action-error", "Review problem", false, Optional.empty(), Optional.empty(), "",
        Optional.empty());
  }

  public Optional<UUID> notificationReference() {
    return ready ? Optional.empty() : cancelReference.or(() -> cleanupExchange);
  }

  private static String type(TicketMetadata ticket, String fallback) {
    return switch (ticket.ticketSubState().map(TicketSubState::name).orElse("")) {
      case "CODE_HEALTH" -> "Code health";
      case "MAINTENANCE_PLAN" -> "Maintenance plan";
      case "MAINTENANCE_EXECUTE" -> "Maintenance execution";
      case "MAINTENANCE_VERIFY" -> "Maintenance verification";
      case "DESIGNING" -> "Design";
      case "MICRO_IMPLEMENTATION" -> "Micro implementation";
      case "IMPLEMENTING" -> "Implementation";
      case "MERGING" -> "Merge";
      case "REVERTING" -> "Revert";
      case "RELEASING" -> "Release";
      case "CANCELING" -> "Cancellation";
      default -> fallback;
    };
  }

  public String heading() {
    return type + " - " + reason
        + retryCount.map(count -> " · " + count + (count == 1 ? " retry" : " retries")).orElse("");
  }
}

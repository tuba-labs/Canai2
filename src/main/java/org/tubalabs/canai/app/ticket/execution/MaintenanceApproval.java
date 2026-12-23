package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.maintenance.MaintenanceOperation;
import org.tubalabs.canai.app.maintenance.MaintenanceOperations;
import org.tubalabs.canai.app.maintenance.MaintenanceTarget;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo.Phase;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenancePlan;

/** A synchronized board can carry evidence, never a live authorization. */
@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class MaintenanceApproval {
  private final BoardPromptManager prompts;
  private final MaintenanceOperations operations;
  private final Clock clock;

  @Autowired
  public MaintenanceApproval(BoardPromptManager prompts, MaintenanceOperations operations) {
    this(prompts, operations, Clock.systemUTC());
  }

  public enum Decision {
    APPROVE, REQUEST_CHANGES, REJECT
  }

  public record Review(long version, UUID round, String digest, Decision decision,
                       String feedback, boolean destructive, boolean administrator) {
  }

  record Permit(TicketDbo queued, UUID plan, TicketInputQuestionDbo question,
                MaintenanceOperation operation, Instant expires) {
  }

  public static String digest(String text) {
    return MaintenanceTarget.digest(text.getBytes(StandardCharsets.UTF_8));
  }

  public void decide(TicketGitRepoStorage store, TicketId id, Path source, Review review) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = store.tickets().find(id).orElseThrow();
      final TicketInputDbo round = store.input().current(id)
          .filter(value -> value.maintenanceReview() && value.id().equals(review.round())
              && !value.readyToResume()
              && value.questionCount() == 1 && value.ticketVersion() == review.version()
              && value.step().filter(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN::equals)
              .isPresent()).orElseThrow(MaintenanceApproval::changed);
      final UUID plan = round.originatingExchange().orElseThrow(MaintenanceApproval::changed);
      final TicketInputQuestionDbo question = store.inputQuestions().list(id, round.id()).getFirst();
      if (ticket.maintenance().isEmpty() || !digest(question.question()).equals(review.digest())) {
        throw changed();
      }
      final boolean approve = review.decision() == Decision.APPROVE;
      final MaintenanceOperation operation = approve
          ? validate(store, source, ticket, question, plan, review, round) : null;
      final String answer = answer(review);
      final Phase phase = switch (review.decision()) {
        case APPROVE -> Phase.APPROVED;
        case REQUEST_CHANGES -> Phase.CHANGES_REQUESTED;
        case REJECT -> Phase.REJECTED;
      };
      final TicketDbo saved = store.decideMaintenance(queue(ticket, phase), round.id(),
          phase, answer);
      if (approve) {
        new MaintenancePermits(store).save(source, new Permit(saved, plan,
            question.toBuilder().answer(Optional.of(answer)).build(), operation,
            clock.instant().plusSeconds(3600)));
      }
      return saved;
    });
  }

  public void cancel(TicketGitRepoStorage store, TicketId id, long version, UUID blocker) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = store.tickets().find(id).orElseThrow();
      if (ticket.maintenance().isEmpty() || ticket.version() != version || ticket.ready()
          || store.input().current(id).filter(TicketInputDbo::maintenanceReview).isPresent()
          || store.blocker(id).filter(item -> item.reference().equals(blocker)).isEmpty()) {
        throw changed();
      }
      new MaintenancePermits(store).discard(id);
      return store.advanceMaintenance(queue(ticket, Phase.REJECTED), blocker,
          Phase.REJECTED, "Canceled at blocker " + blocker + ". Prior effects retained.");
    });
  }

  private static String answer(Review review) {
    final String text = review.feedback().strip();
    if (review.decision() == Decision.REQUEST_CHANGES && text.isBlank()) {
      throw new IllegalArgumentException("Describe the requested changes.");
    }
    if (review.decision() == Decision.APPROVE && !text.isBlank()) {
      throw new IllegalArgumentException("Use Request changes to revise the plan.");
    }
    if (review.decision() != Decision.APPROVE) {
      return review.decision().name() + "\n" + RepairEvidence.safe(text);
    }
    return review.decision().name() + (review.destructive() ? " · deletion authorized" : "")
        + (review.administrator() ? " · administrator access authorized" : "");
  }

  private static TicketDbo queue(TicketDbo ticket, Phase phase) {
    return switch (phase) {
      case APPROVED -> ticket.toBuilder().ready(true).ticketSubState(
          Optional.of(TicketStatus.RUNNING.substate().MAINTENANCE_EXECUTE)).build();
      case REJECTED -> ticket.toBuilder().status(TicketStatus.DONE).ready(false)
          .ticketSubState(Optional.empty()).build();
      default -> ticket.toBuilder().ready(true).build();
    };
  }

  private MaintenanceOperation validate(TicketGitRepoStorage store, Path source, TicketDbo ticket,
      TicketInputQuestionDbo question, UUID plan, Review review, TicketInputDbo round) {
    final Scope scope = round.maintenanceScope().orElseThrow();
    if ((scope == Scope.ADMINISTRATOR) != review.administrator()
        || (scope == Scope.LOCAL_FILESYSTEM) != review.destructive()) {
      throw new IllegalArgumentException("Confirm the exact privileges shown in the plan.");
    }
    try {
      final MaintenanceOperation operation = operations.plan(source, ticket);
      if (operation.scope() != scope || !matches(store, question, plan, operation)) {
        throw changed();
      }
      return operation;
    } catch (final IOException unavailable) {
      throw new IllegalArgumentException("Target unavailable. Request a new plan.", unavailable);
    }
  }

  Optional<Permit> consume(TicketGitRepoStorage store, TicketDbo ticket, Path source) {
    return store.readConsistently(ticket.id(), () -> new MaintenancePermits(store)
        .consume(source, ticket).filter(permit -> valid(store, permit)));
  }

  Permit pendingInstallation(TicketGitRepoStorage store, TicketDbo current, Path source,
      MaintenanceEventDbo decision) {
    // Starting or retrying read-only confirmation changes readiness and the core version.
    // Reconstruct only those two fields. All other approved fields remain bound to the receipt.
    final TicketDbo queued = current.toBuilder().version(decision.version()).ready(true).build();
    final Permit permit = new MaintenancePermits(store).pending(source, queued);
    requireUnexpired(permit, current);
    if (current.version() < decision.version() || !matchesDecision(store, permit)) {
      throw new ApprovalUnavailable("Reviewed plan or approval evidence changed.");
    }
    final MaintenanceOperation inspected;
    try {
      inspected = operations.plan(source, current);
    } catch (final IOException | IllegalArgumentException unavailable) {
      throw new ApprovalUnavailable("Installation target or permissions unavailable.", unavailable);
    }
    if (inspected.scope() != permit.operation().scope()) {
      throw new ApprovalUnavailable("Installation scope or required privileges changed.");
    }
    if (!inspected.target().equals(permit.operation().target())) {
      throw new ApprovalUnavailable("Installation destination changed.");
    }
    if (!inspected.equals(permit.operation())) {
      throw new ApprovalUnavailable("Release package or archive cache location changed.");
    }
    requireUnexpired(permit, current);
    return permit;
  }

  private void requireUnexpired(Permit permit, TicketDbo current) {
    if (!clock.instant().isBefore(permit.expires())) {
      throw new ApprovalUnavailable("Approval expired at " + permit.expires()
          + (current.version() == permit.queued().version() ? " while queued for a worker."
              : " during read-only confirmation or recovery."));
    }
  }

  boolean valid(TicketGitRepoStorage store, Permit permit) {
    return clock.instant().isBefore(permit.expires()) && matchesDecision(store, permit);
  }

  private boolean matchesDecision(TicketGitRepoStorage store, Permit permit) {
    final TicketInputQuestionDbo question = permit.question();
    final List<MaintenanceEventDbo> decisions = store.maintenanceEvents()
        .requireAll(question.ticketId()).stream()
        .filter(event -> event.version() >= permit.queued().version()).toList();
    return decisions.size() == 1
        && decisions.getFirst().version() == permit.queued().version()
        && decisions.getFirst().phase() == Phase.APPROVED
        && decisions.getFirst().planId().equals(permit.plan())
        && decisions.getFirst().detail().equals(question.answer().orElseThrow())
        && store.input().find(question.ticketId(), question.roundId())
            .filter(round -> round.state() == TicketInputDbo.State.RESUMED
                && round.maintenanceScope().filter(permit.operation().scope()::equals).isPresent()
                && round.ticketVersion() == permit.queued().version()
                && round.originatingExchange().filter(permit.plan()::equals).isPresent()).isPresent()
        && store.inputQuestions().find(question.ticketId(), question.roundId(), question.id())
            .filter(question::equals).isPresent()
        && matches(store, question, permit.plan(), permit.operation());
  }

  private boolean matches(TicketGitRepoStorage store, TicketInputQuestionDbo question,
      UUID plan, MaintenanceOperation operation) {
    final TicketId id = question.ticketId();
    try {
      return store.prompts().find(id, plan).filter(request ->
          request.type() == PromptType.MAINTENANCE_PLAN).flatMap(request ->
          store.promptResponses().find(id, plan).filter(response -> response.successfullyCalled())
              .map(reply -> prompts.validateSaved(request, reply.message())))
          .filter(reply -> reply instanceof MaintenancePlan proposed
              && question.question().equals(operation.review(proposed))).isPresent();
    } catch (final IllegalArgumentException invalid) {
      return false;
    }
  }

  private static TicketOptimisticLockingException changed() {
    return new TicketOptimisticLockingException("Plan changed. Request another review.");
  }
}

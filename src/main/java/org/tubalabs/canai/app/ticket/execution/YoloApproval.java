package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.YoloSettingsDbo;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval.Decision;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.YoloPlan;

/** Local, single-attempt authority. Never reconstruct it from ticket history. */
@Service
@RequiredArgsConstructor
public class YoloApproval {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final Map<Key, Permit> permits = new ConcurrentHashMap<>();

  private record Key(TicketGitRepoStorage store, TicketId id) {
  }

  record Permit(TicketDbo queued, Optional<String> plan, boolean leaveWorkOpen) {
    String scope() {
      return plan.orElse("Authorized for one attempt without a plan.");
    }
  }

  @EventListener(OwnershipAcquired.class)
  void clear() {
    permits.clear();
  }

  public void ready(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version,
      boolean planning, boolean leaveWorkOpen) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = require(store, id, version);
      final YoloSettingsDbo policy = enabled(board);
      if (ticket.status() != TicketStatus.TODO || policy.planningRequired() != planning) {
        throw changed();
      }
      final TicketDbo queued = store.tickets().saveTicket(ticket.toBuilder()
          .status(TicketStatus.RUNNING).ready(true)
          .ticketSubState(Optional.of(planning ? STEPS.YOLO_PLAN : STEPS.YOLO_EXECUTE)).build());
      if (!planning) {
        permits.put(new Key(store, id), new Permit(queued, Optional.empty(), leaveWorkOpen));
      }
      return queued;
    });
  }

  public void decide(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version,
      UUID round, String digest, Decision decision, String feedback, boolean leaveWorkOpen) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = require(store, id, version);
      final TicketInputDbo review = store.input().current(id)
          .filter(item -> item.yoloReview() && item.id().equals(round))
          .orElseThrow(YoloApproval::changed);
      final String text = store.inputQuestions().list(id, round).getFirst().question();
      if (!MaintenanceApproval.digest(text).equals(digest)) {
        throw changed();
      }
      final boolean approve = decision == Decision.APPROVE;
      if (decision != Decision.REJECT) {
        enabled(board);
      }
      if (approve) {
        verify(store, id, review.originatingExchange().orElseThrow(), text);
      }
      if (approve && !feedback.isBlank()
          || decision == Decision.REQUEST_CHANGES && feedback.isBlank()) {
        throw new IllegalArgumentException("Use Request changes with feedback to revise the plan.");
      }
      final TicketDbo next = switch (decision) {
        case REJECT -> unready(ticket);
        case REQUEST_CHANGES -> ticket.toBuilder().ready(true).build();
        case APPROVE -> ticket.toBuilder().ticketSubState(Optional.of(STEPS.YOLO_EXECUTE))
            .ready(true).build();
      };
      final String answer = decision.name() + (feedback.isBlank() ? ""
          : "\n" + RepairEvidence.safe(feedback.strip()));
      final TicketDbo queued = store.decideYolo(next, round, answer);
      if (approve) {
        permits.put(new Key(store, id), new Permit(queued, Optional.of(text), leaveWorkOpen));
      }
      return queued;
    });
  }

  private void verify(TicketGitRepoStorage store, TicketId id, UUID exchange, String text) {
    store.prompts().find(id, exchange).filter(item -> item.type() == PromptType.YOLO_PLAN)
        .flatMap(request -> store.promptResponses().find(id, exchange)
            .filter(response -> response.successfullyCalled())
            .map(response -> prompts.validateSaved(request, response.message())))
        .filter(reply -> reply instanceof YoloPlan plan && plan.review().equals(text))
        .orElseThrow(YoloApproval::changed);
  }

  Optional<Permit> consume(TicketExecution execution, TicketDbo ticket) throws IOException {
    final YoloSettingsDbo policy = enabled(execution.board());
    final Permit permit = permits.remove(new Key(execution.store(), ticket.id()));
    if (permit == null || !permit.queued().equals(ticket)
        || policy.planningRequired() && permit.plan().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(permit);
  }

  static TicketDbo unready(TicketDbo ticket) {
    return ticket.toBuilder().status(TicketStatus.TODO).ticketSubState(Optional.empty())
        .ready(false).build();
  }

  private YoloSettingsDbo enabled(BoardBaseDbo board) throws IOException {
    final YoloSettingsDbo policy = settings.yolo(board);
    if (!policy.enabled()) {
      throw new IllegalArgumentException("YOLO tickets are disabled on this board.");
    }
    return policy;
  }

  private static TicketDbo require(TicketGitRepoStorage store, TicketId id, long version) {
    return store.tickets().find(id)
        .filter(ticket -> ticket.type() == TicketType.YOLO && ticket.version() == version)
        .orElseThrow(YoloApproval::changed);
  }

  private static TicketOptimisticLockingException changed() {
    return new TicketOptimisticLockingException("Check the ticket and board’s YOLO settings.");
  }
}

package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.BacklogPlan;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.CreationAssignments;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationExchanges;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.PlanScope;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

/** A turn may stage one ticket selection or plan, plus one independently reviewed finding. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ProposalSession implements AutoCloseable {
  public enum Tool {
    STAGE_TICKET_DRAFTS, STAGE_KNOWLEDGE, PROPOSE_BACKLOG_PLAN
  }

  private final BoardBaseDbo board;
  private final Conversation chat;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final EngineChoice engine;
  private Optional<Proposals> drafts = Optional.empty();
  private Optional<KnowledgeRequest> knowledge = Optional.empty();
  private Optional<BacklogPlan> plan = Optional.empty();
  private boolean closed;

  public synchronized boolean permits(BoardBaseDbo target, Tool tool) {
    final Turn turn = chat.latest().orElseThrow();
    if (closed || !board.equals(target) || chat.header().privateChat()
        || turn.message().interview().isPresent()) {
      return false;
    }
    if (turn.message().kind() == Kind.CHAT) {
      try {
        return tool != Tool.STAGE_KNOWLEDGE || !memories.disabled(board);
      } catch (final IOException unavailable) {
        return false;
      }
    }
    return turn.message().automatic() ? tool == Tool.PROPOSE_BACKLOG_PLAN
        : tool == Tool.STAGE_TICKET_DRAFTS;
  }

  private void check(BoardBaseDbo target, Tool tool, boolean valid) {
    if (!permits(target, tool) || !valid) {
      throw new InvestigationConflict("Unavailable or different proposal already staged.");
    }
  }

  public synchronized void stage(BoardBaseDbo target, Proposals value) throws IOException {
    check(target, Tool.STAGE_TICKET_DRAFTS, plan.isEmpty() && drafts.orElse(value).equals(value));
    final Turn turn = chat.latest().orElseThrow();
    final List<UUID> files = chat.files().map(InvestigationFileDbo::id).toList();
    if (value.tickets().isEmpty()
        || turn.message().kind() == Kind.SINGLE && value.tickets().size() != 1) {
      throw new IllegalArgumentException("Check the number of drafts.");
    }
    for (final Proposal input : value.tickets()) {
      final Proposal draft = turn.message().order().map(order -> order.apply(input)).orElse(input);
      if (!draft.dependsOnTicketIds().isEmpty()) {
        if (draft.dependsOnTicketIds().stream().anyMatch(tickets.display(board)::isYolo)) {
          throw new IllegalArgumentException("Unavailable prerequisite.");
        }
        CreationAssignments.validate(tickets.forBoard(board).dependencies(),
            draft.dependsOnTicketIds());
      }
      if (!files.containsAll(draft.attachmentIds()) || draft.text().isBlank()
          || !draft.attachmentIds().containsAll(TicketAttachmentReferences.in(draft.text()))
          || draft.proposedTestableGoals().stream().anyMatch(goal ->
              !draft.attachmentIds().containsAll(TicketAttachmentReferences.in(goal)))
          || draft.work().type() == TicketType.YOLO && (!settings.yolo(board).enabled()
              || !"codex".equals(draft.implementationEngine().harness()))) {
        throw new IllegalArgumentException("Check work type and attachments.");
      }
    }
    drafts = Optional.of(value);
  }

  public synchronized void stage(BoardBaseDbo target, KnowledgeRequest value) {
    check(target, Tool.STAGE_KNOWLEDGE, knowledge.orElse(value).equals(value));
    knowledge = Optional.of(value);
  }

  public synchronized void stage(BoardBaseDbo target, PlanScope value, List<Assignment> assignments)
      throws IOException {
    check(target, Tool.PROPOSE_BACKLOG_PLAN, drafts.isEmpty()
        && plan.map(item -> item.scope().equals(value) && item.assignments().equals(assignments))
            .orElse(true));
    if (plan.isEmpty()) {
      if (!assignments.isEmpty()) {
        new CreationAssignments(assignments, value.maximum())
            .validate(tickets.forBoard(board).dependencies());
      }
      plan = Optional.of(BacklogPlan.prepare(board.id(), chat, value, assignments,
          tickets.display(board),
          settings.loadTicketDefaults(board), engine,
          List.copyOf(memories.forBoard(board).listCategories()), settings.yolo(board).enabled()));
    }
  }

  synchronized void save(InvestigationExchanges exchanges) throws IOException {
    close();
    final Turn turn = chat.latest().orElseThrow();
    if (turn.message().kind() != Kind.CHAT && plan.isEmpty() && drafts.isEmpty()) {
      throw new InvestigationConflict("No proposal staged. Retry the ticket request.");
    }
    if (knowledge.isPresent()) {
      memories.requireEnabled(board);
    }
    exchanges.suggestions(turn, drafts, knowledge, plan);
  }

  @Override
  public synchronized void close() {
    closed = true;
  }
}

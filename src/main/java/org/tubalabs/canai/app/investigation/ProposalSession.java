package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.edit.DraftEditing;
import org.tubalabs.canai.app.ticket.edit.DraftText;
import org.tubalabs.canai.board.investigation.BacklogPlan;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.CreationAssignments;
import org.tubalabs.canai.board.investigation.DiscussionText;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationExchanges;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.PlanScope;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.export.AttemptExports;
import org.tubalabs.canai.integration.ai.export.ExportRequest;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

/** A turn may stage one ticket selection or plan, plus one independently reviewed finding. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ProposalSession implements AutoCloseable {
  public enum Tool {
    STAGE_TICKET_DRAFTS, STAGE_KNOWLEDGE, PROPOSE_BACKLOG_PLAN, READ_INVESTIGATION,
    GENERATE_ATTACHMENT, LIST_MEDIA
  }

  private final BoardBaseDbo board;
  private final Conversation chat;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final EngineChoice engine;
  private final InvestigationStore store;
  private final Set<UUID> references;
  private final AttemptExports outputs;
  private Optional<Proposals> drafts = Optional.empty();
  private Optional<KnowledgeRequest> knowledge = Optional.empty();
  private Optional<BacklogPlan> plan = Optional.empty();
  private boolean closed;

  public boolean downloadsOnly() {
    return store.local() || chat.header().privateChat();
  }

  public synchronized boolean permits(BoardBaseDbo target, Tool tool) {
    return !closed && board.equals(target) && allowed(tool);
  }

  private boolean allowed(Tool tool) {
    final Turn turn = chat.latest().orElseThrow();
    if (chat.header().yolo() || turn.message().interview().isPresent()) {
      return false;
    }
    if (tool == Tool.GENERATE_ATTACHMENT || tool == Tool.LIST_MEDIA) {
      return turn.message().kind() == Kind.CHAT && !turn.message().automatic()
          && store.local() == chat.header().privateTicket();
    }
    if (downloadsOnly()) {
      return false;
    }
    if (turn.message().kind() == Kind.CHAT) {
      if (tool == Tool.READ_INVESTIGATION) {
        return !references.isEmpty();
      }
      try {
        return tool != Tool.STAGE_KNOWLEDGE || !memories.disabled(board);
      } catch (final IOException unavailable) {
        return false;
      }
    }
    return turn.message().automatic() ? tool == Tool.PROPOSE_BACKLOG_PLAN
        : tool == Tool.STAGE_TICKET_DRAFTS;
  }

  public synchronized List<AttemptExports.Metadata> media(BoardBaseDbo target) {
    check(target, Tool.LIST_MEDIA, true);
    return outputs.media();
  }

  public synchronized AttemptExports.Metadata generate(BoardBaseDbo target, ExportRequest request)
      throws IOException {
    if (!permits(target, Tool.GENERATE_ATTACHMENT)) {
      throw new InvestigationConflict("Attachment generation unavailable.");
    }
    return outputs.generate(request, () -> DiscussionText.download(chat));
  }

  public synchronized String passage(BoardBaseDbo target, UUID id, String query, int offset)
      throws IOException {
    if (!permits(target, Tool.READ_INVESTIGATION) || !references.contains(id)) {
      throw new InvestigationConflict("Unavailable investigation reference.");
    }
    return InvestigationPassage.read(store.read(id), query, offset);
  }

  private void check(BoardBaseDbo target, Tool tool, boolean valid) {
    if (!permits(target, tool) || !valid) {
      throw new InvestigationConflict("Unavailable or different proposal already staged.");
    }
  }

  // The harness closes tool access before returning the final reply.
  synchronized void accept(PromptReply reply) throws IOException {
    if (!(reply instanceof PromptReply.Answer answer)) {
      return;
    }
    if (answer.plan() != null) {
      if (!allowed(Tool.PROPOSE_BACKLOG_PLAN)) {
        throw new InvestigationConflict("Backlog proposals unavailable.");
      }
      acceptPlan(answer.plan().scope(), answer.plan().assignments());
    }
    if (!answer.tickets().isEmpty()) {
      if (!allowed(Tool.STAGE_TICKET_DRAFTS)) {
        throw new InvestigationConflict("Ticket drafts unavailable.");
      }
      acceptDrafts(new Proposals(answer.tickets()));
    }
  }

  public synchronized void stage(BoardBaseDbo target, Proposals value) throws IOException {
    check(target, Tool.STAGE_TICKET_DRAFTS, true);
    acceptDrafts(value);
  }

  private void acceptDrafts(Proposals value) throws IOException {
    final boolean discovery = chat.discovering();
    if (discovery && value.tickets().size() != 1) {
      throw new InvestigationConflict("Propose one sequential parent.");
    }
    final Proposals validated = new Proposals(value.tickets().stream()
        .map(input -> validateSubtasks(input, discovery)).toList());
    if (plan.isPresent() || !drafts.orElse(validated).equals(validated)) {
      throw new InvestigationConflict("Different proposal already staged.");
    }
    final Turn turn = chat.latest().orElseThrow();
    final List<UUID> files = chat.files().map(InvestigationFileDbo::id).toList();
    if (value.tickets().isEmpty()
        || turn.message().kind() == Kind.SINGLE && value.tickets().size() != 1) {
      throw new IllegalArgumentException("Check the number of drafts.");
    }
    for (final Proposal input : validated.tickets()) {
      final Proposal draft = turn.message().order().map(order -> order.apply(input)).orElse(input);
      if (input.work().type() == TicketType.SEQUENTIAL
          && draft.work().type() != TicketType.SEQUENTIAL) {
        throw new InvestigationConflict("The selected template fixes a different ticket type. "
            + "Use a compatible template for Sequential subtasks.");
      }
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
    drafts = Optional.of(validated);
  }

  private static Proposal validateSubtasks(Proposal input, boolean discovery) {
    if (!discovery && input.work().type() != TicketType.SEQUENTIAL) {
      return input;
    }
    final SubtaskList list = SubtaskList.parse(input.text());
    return input.toBuilder().text(list.draft())
        .work(new TicketWork(TicketType.SEQUENTIAL, "", "")).build();
  }

  public synchronized void stage(BoardBaseDbo target, KnowledgeRequest value) {
    check(target, Tool.STAGE_KNOWLEDGE, knowledge.orElse(value).equals(value));
    knowledge = Optional.of(value);
  }

  public synchronized void stage(BoardBaseDbo target, PlanScope value, List<Assignment> assignments)
      throws IOException {
    check(target, Tool.PROPOSE_BACKLOG_PLAN, true);
    acceptPlan(value, assignments);
  }

  private void acceptPlan(PlanScope value, List<Assignment> assignments) throws IOException {
    if (drafts.isPresent() || plan.filter(item -> !item.scope().equals(value)
        || !item.assignments().equals(assignments)).isPresent()) {
      throw new InvestigationConflict("Different proposal already staged.");
    }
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

  void save(DraftEditing editing, HarnessResult result) throws IOException {
    final Turn turn = chat.latest().orElseThrow();
    if ((chat.discovering() || turn.message().kind() != Kind.CHAT)
        && plan.isEmpty() && drafts.isEmpty()) {
      throw new InvestigationConflict("No proposal staged. Retry the ticket request.");
    }
    if (knowledge.isPresent()) {
      memories.requireEnabled(board);
    }
    final InvestigationExchanges exchanges = store.exchanges();
    exchanges.suggestions(turn, drafts, knowledge, plan);
    if (drafts.isPresent() && !chat.discovering()
        && settings.boardOverrides(board).editTicketDrafts()) {
      exchanges.beginReview(turn, result.threadId().orElseThrow());
      final List<Proposal> originals = drafts.get().tickets().stream()
          .map(input -> turn.message().order().map(order -> order.apply(input)).orElse(input))
          .toList();
      final List<DraftText> text = new ArrayList<>();
      for (final Proposal draft : originals) {
        text.add(new DraftText(text.size() + 1, draft.title(), draft.text(),
            draft.proposedTestableGoals(), draft.templateValues(),
            draft.work().type() == TicketType.SEQUENTIAL));
      }
      final DraftEditing.Result edit = editing.investigation(board, store, chat, engine,
          result.threadId(), result.response(), text, originals);
      if (!edit.failed() && !Thread.currentThread().isInterrupted()) {
        exchanges.reviewed(turn, new Proposals(edit.drafts().stream().map(copy ->
            originals.get(copy.number() - 1).toBuilder().title(copy.title()).text(copy.text())
                .proposedTestableGoals(copy.goals()).build()).toList()));
      }
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
  }
}

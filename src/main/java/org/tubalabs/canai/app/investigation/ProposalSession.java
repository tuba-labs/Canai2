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
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.export.AttemptExports;
import org.tubalabs.canai.integration.ai.export.ExportException;
import org.tubalabs.canai.integration.ai.prompts.contract.AnswerFile;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

/** A turn may stage one ticket selection or plan, alongside individual knowledge decisions. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ProposalSession implements AutoCloseable {
  public enum Tool {
    READ_INVESTIGATION, LIST_MEDIA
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
  private final Optional<KnowledgeVersion> version;
  private List<KnowledgeChange> products = List.of();
  private List<KnowledgeChange> lessons = List.of();
  private Optional<Proposals> drafts = Optional.empty();
  private Optional<KnowledgeRequest> knowledge = Optional.empty();
  private Optional<BacklogPlan> plan = Optional.empty();
  private boolean closed;

  Optional<String> revision() {
    return version.map(KnowledgeVersion::revision);
  }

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
    if (tool == Tool.LIST_MEDIA) {
      return turn.message().kind() == Kind.CHAT && !turn.message().automatic()
          && store.local() == chat.header().privateTicket();
    }
    return !downloadsOnly() && turn.message().kind() == Kind.CHAT && !references.isEmpty();
  }

  public synchronized List<AttemptExports.Metadata> media(BoardBaseDbo target) {
    if (!permits(target, Tool.LIST_MEDIA)) {
      throw new InvestigationConflict("Media unavailable.");
    }
    return outputs.media();
  }

  List<AnswerFile> files(List<AnswerFile> requested) {
    if (!allowed(Tool.LIST_MEDIA)) {
      throw new InvestigationConflict("Attachments unavailable.");
    }
    final List<AnswerFile> files = new ArrayList<>();
    for (final AnswerFile file : requested) {
      if (file.format() == null) {
        files.add(file);
      } else {
        try {
          final AttemptExports.Metadata export = outputs.generate(file.recipe(),
              () -> DiscussionText.download(chat));
          files.add(file.generated(export.fileId()));
        } catch (final IOException | ExportException unavailable) {
          // Preserve the answer and any other downloads that were generated successfully.
        }
      }
    }
    return List.copyOf(files);
  }

  public synchronized String passage(BoardBaseDbo target, UUID id, String query, int offset)
      throws IOException {
    if (!permits(target, Tool.READ_INVESTIGATION) || !references.contains(id)) {
      throw new InvestigationConflict("Unavailable investigation reference.");
    }
    return InvestigationPassage.read(store.read(id), query, offset);
  }

  // The harness closes tool access before returning the final reply.
  synchronized void accept(PromptReply reply) throws IOException {
    if (!(reply instanceof PromptReply.Answer answer)) {
      return;
    }
    final Turn turn = chat.latest().orElseThrow();
    final boolean discussion = turn.message().kind() == Kind.CHAT;
    final boolean restricted = downloadsOnly() || chat.header().yolo()
        || turn.message().interview().isPresent();
    if (answer.saveRequest() != null || !answer.proposedProductKnowledge().isEmpty()
        || !answer.lessons().isEmpty()) {
      if (restricted || !discussion || version.isEmpty() || memories.disabled(board)) {
        throw new InvestigationConflict("Knowledge proposals unavailable.");
      }
      knowledge = Optional.ofNullable(answer.saveRequest());
      products = answer.proposedProductKnowledge();
      lessons = answer.lessons();
    }
    if (answer.plan() != null) {
      if (restricted || !discussion && !turn.message().automatic()) {
        throw new InvestigationConflict("Backlog proposals unavailable.");
      }
      acceptPlan(answer.plan().scope(), answer.plan().assignments());
    }
    if (!answer.tickets().isEmpty()) {
      if (restricted || !discussion && turn.message().automatic()) {
        throw new InvestigationConflict("Ticket drafts unavailable.");
      }
      acceptDrafts(new Proposals(answer.tickets()));
    }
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
    if (!products.isEmpty() || !lessons.isEmpty()) {
      memories.investigation(board).reviews().propose(turn.attempt().id(),
          version.orElseThrow().snapshot().revisions(), products, lessons);
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
  }
}

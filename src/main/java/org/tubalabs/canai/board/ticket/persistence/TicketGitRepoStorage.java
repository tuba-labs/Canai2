package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.comments.TicketCommentService;
import org.tubalabs.canai.board.ticket.design.TicketRunningDesignService;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionService;
import org.tubalabs.canai.board.ticket.input.TicketInputService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryService;
import org.tubalabs.canai.board.ticket.persistence.attachments.FileAttachments;
import org.tubalabs.canai.board.ticket.persistence.comments.FileComments;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketActivityFile;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.input.FileTicketInput;
import org.tubalabs.canai.board.ticket.persistence.memory.FileConnectedMemories;
import org.tubalabs.canai.board.ticket.persistence.memory.FileMemoryCategories;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRequests;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptResponses;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.persistence.testablegoal.FileGoals;
import org.tubalabs.canai.board.ticket.persistence.testablegoal.FileTestResponses;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemProvider;

/**
 * Repository operations for one source checkout. The board runtime owns this instance.
 */
@Getter
@Accessors(fluent = true)
public final class TicketGitRepoStorage implements ProblemProvider {
  @Getter(AccessLevel.NONE)
  private final TicketBoard board;
  @Getter(AccessLevel.NONE)
  private final FileTickets core;
  private final TicketHistoryService history;
  @Getter(AccessLevel.NONE)
  private final FileAttachments attachments;
  private final TicketCommentService comments;
  private final TicketRunningDesignService design;
  @Getter(AccessLevel.NONE)
  private final FilePromptRequests prompts;
  private final TicketPromptResponseService promptResponses;
  @Getter(AccessLevel.NONE)
  private final FileMemoryCategories categories;
  private final TicketMemoryService memories;
  @Getter(AccessLevel.NONE)
  private final FileGoals goals;
  private final TicketTestResponseService testResponses;
  private final TicketInputService input;
  private final TicketInputQuestionService inputQuestions;

  public TicketGitRepoStorage(Path sourceCheckout, TicketIdGenerator ids, Clock clock,
      IoSupplier<BoardSettingsDbo> defaults) throws IOException {
    this(sourceCheckout, ids, clock, defaults, new TicketDocuments());
  }

  public TicketGitRepoStorage(Path sourceCheckout, TicketIdGenerator ids, Clock clock,
      IoSupplier<BoardSettingsDbo> defaults, TicketDocuments documents) throws IOException {
    board = new TicketBoard(sourceCheckout, clock, defaults);
    core = new FileTickets(board, ids);
    history = core;
    attachments = new FileAttachments(board, documents.ticketAttachments());
    comments = new FileComments(board, documents.ticketComments());
    design = new FileTicketDesign(board);
    final ChildRecords<TicketPromptRequestDbo> requests = new ChildRecords<>(board,
        documents.promptRequests());
    final FilePromptResponses responses = new FilePromptResponses(board, requests,
        documents.promptResponses());
    prompts = new FilePromptRequests(board, requests, responses);
    promptResponses = responses;
    categories = new FileMemoryCategories(board, documents.ticketCategories());
    memories = new FileConnectedMemories(board, documents.ticketMemories());
    goals = new FileGoals(board, documents.ticketGoals(), documents.testResponses().folder());
    testResponses = new FileTestResponses(board, goals, documents.testResponses());
    final FileTicketInput interviews = new FileTicketInput(board, documents.interviewRounds(),
        new ChildRecords<>(board, documents.interviewQuestions()));
    input = interviews;
    inputQuestions = interviews.questions();
  }

  public TicketService tickets() {
    return core;
  }

  /** Holds the ticket lock while the caller composes independent repository reads. */
  public <T> T readConsistently(TicketId id, IoSupplier<T> operation) {
    return board.at(id, directory -> operation.get());
  }

  public TicketMetadata metadata(TicketId id) {
    return board.at(id, board::metadata);
  }

  public String description(TicketId id) {
    return board.at(id, core::description);
  }

  public OffsetDateTime lastActivity(TicketId id) {
    return board.at(id, directory -> board.read(directory.resolve(TicketActivityFile.NAME),
        () -> TicketActivityFile.read(board.files(), directory))
        .orElseGet(() -> board.metadata(directory).created()));
  }

  public TicketMemoryCategoryService categories() {
    return categories;
  }

  public TicketAttachmentService attachments() {
    return attachments;
  }

  public TicketGoalService goals() {
    return goals;
  }

  public TicketPromptService prompts() {
    return prompts;
  }

  /** Publishes the initial ticket and the submitted child records in one directory move. */
  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId) {
    return register(draft, categoryIds, goalTexts, uploads, userId, List.of());
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts) {
    return core.createTicket(draft, (ticket, write) -> {
      categories.stageInitial(write, ticket.id(), categoryIds, userId, ticket.created());
      goals.stageInitial(write, ticket.id(), goalTexts, userId, ticket.created());
      attachments.stageInitial(write, ticket.id(), uploads, userId, ticket.created());
      prompts.stageInitial(write, ticket.id(), attempts);
    });
  }

  public Children children(TicketId id) {
    return board.at(id, directory -> new Children(
        categories.list(id).stream().sorted(Comparator.comparing(TicketMemoryCategoryDbo::id))
            .toList(),
        goals.list(id, false),
        attachments.list(id).stream().sorted(Comparator.comparing(TicketAttachmentDbo::id))
            .toList()));
  }

  public TicketDbo edit(TicketId id, Edit edit) {
    return core.edit(id, edit.version(), edit.draft(), () -> {
      final Children previous = children(id);
      if (!previous.revision().equals(edit.childrenRevision())) {
        throw new TicketOptimisticLockingException("The ticket contents changed.");
      }
      final Set<UUID> withHistory = goals.withHistory(id, previous.goals());
      return (ticket, write) -> {
        final OffsetDateTime now = board.now();
        categories.stageEdits(write, id, edit.categories(), previous.categories(),
            edit.user(), now);
        goals.stageEdits(write, id, edit.goals(), previous.goals(), withHistory, edit.user(), now);
        attachments.stageEdits(write, id, edit.uploads(), previous.attachments(),
            edit.retainedAttachments(), edit.user(), now);
      };
    });
  }

  public record Edit(long version, String childrenRevision, TicketDraft draft,
                     List<String> categories, List<TicketGoalEdit> goals,
                     List<TicketAttachmentUpload> uploads, Set<UUID> retainedAttachments,
                     String user) {
  }

  public record Children(List<TicketMemoryCategoryDbo> categories,
                         List<TicketTestableGoalDbo> goals,
                         List<TicketAttachmentDbo> attachments) {
    public String revision() throws IOException {
      try {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(TicketYaml.bytes(this)));
      } catch (final NoSuchAlgorithmException e) {
        throw new IllegalStateException("SHA-256 is unavailable", e);
      }
    }
  }

  /**
   * Rebuilds the location index after an external checkout, merge or manual recovery.
   */
  public void refresh() {
    board.refresh();
  }

  @Override
  public List<Problem> problems() {
    return new TicketIntegrity(this, board).inspect();
  }

  public List<Problem> unresolvedMemories(MemoryService catalog) {
    return new TicketIntegrity(this, board).unresolved(catalog);
  }
}

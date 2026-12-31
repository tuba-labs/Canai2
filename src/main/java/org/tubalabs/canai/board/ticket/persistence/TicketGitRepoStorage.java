package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.BacklogChange;
import org.tubalabs.canai.board.ticket.InvalidFeedbackField;
import org.tubalabs.canai.board.ticket.PlanReceiptDbo;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.actions.todo.SetPriorityAction;
import org.tubalabs.canai.board.ticket.advice.BlockerMessages;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationService;
import org.tubalabs.canai.board.ticket.combine.MergeReview;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentService;
import org.tubalabs.canai.board.ticket.design.TicketRunningDesignService;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.HealthBatchDbo;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.history.TicketActivityDbo;
import org.tubalabs.canai.board.ticket.history.TicketPreparationDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo.FailedRun;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionService;
import org.tubalabs.canai.board.ticket.input.TicketInputService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryService;
import org.tubalabs.canai.board.ticket.persistence.attachments.FileAttachments;
import org.tubalabs.canai.board.ticket.persistence.comments.FileComments;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketActivityFile;
import org.tubalabs.canai.board.ticket.persistence.files.TicketChange;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions.CategoryDecision;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.input.FileTicketInput;
import org.tubalabs.canai.board.ticket.persistence.memory.FileConnectedMemories;
import org.tubalabs.canai.board.ticket.persistence.memory.FileMemoryCategories;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptDiagnostics;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRequests;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptResponses;
import org.tubalabs.canai.board.ticket.persistence.prompts.FilePromptRetries;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.persistence.testablegoal.FileGoals;
import org.tubalabs.canai.board.ticket.persistence.testablegoal.FileTestResponses;
import org.tubalabs.canai.board.ticket.persistence.testablegoal.TicketTesting;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketKnowledgeContextDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.prompts.TicketPublicationDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.recovery.RecoveryRequest;
import org.tubalabs.canai.board.ticket.recovery.TicketRecoveries;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskService;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow.Decision;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemProvider;

/**
 * Repository operations for one data checkout. The board runtime owns this instance.
 */
@Getter
@Accessors(fluent = true)
public final class TicketGitRepoStorage implements ProblemProvider {
  @Getter(AccessLevel.NONE)
  private final TicketBoard board;
  @Getter(AccessLevel.NONE)
  private final boolean stale;
  @Getter(AccessLevel.NONE)
  private final IoSupplier<BoardSettingsDbo> defaults;
  private final Path checkout;
  @Getter(AccessLevel.NONE)
  private final TicketDocuments documents;
  @Getter(AccessLevel.NONE)
  private final TicketIdGenerator ids;
  @Getter(AccessLevel.NONE)
  private final TicketPromptResponseService.Pricing pricing;
  @Getter(AccessLevel.NONE)
  private final FileTickets core;
  private final SubtaskService subtasks;
  private final TicketHistoryService history;
  private final ChildRecords<TicketActivityDbo> activities;
  private final ChildRecords<TicketPreparationDbo> preparations;
  private final ChildRecords<HealthBatchDbo> healthBatches;
  private final ChildRecords<ManualHookDbo> manualHooks;
  private final ChildRecords<TicketOriginDbo> origins;
  private final ChildRecords<PlanReceiptDbo> planReceipts;
  @Getter(AccessLevel.NONE)
  private final FileAttachments attachments;
  private final TicketCommentService comments;
  private final TicketRunningDesignService design;
  @Getter(AccessLevel.NONE)
  private final FilePromptRequests prompts;
  @Getter(AccessLevel.NONE)
  private final FilePromptRetries retries;
  private final PublicationFailures publications;
  @Getter(AccessLevel.NONE)
  private final FilePromptResponses promptResponses;
  @Getter(AccessLevel.NONE)
  private final FileMemoryCategories categories;
  private final TicketMemoryService memories;
  @Getter(AccessLevel.NONE)
  private final FileGoals goals;
  private final TicketTestResponseService testResponses;
  private final AiTests aiTests;
  private final TicketTesting testing;
  private final TicketInputService input;
  private final TicketInputQuestionService inputQuestions;
  private final BlockerMessages blockerMessages;
  private final TicketCancellationService cancellations;
  private final FileTicketLeases leases;
  private final CandidateTests candidateTests;
  private final FileReleases releases;
  private final FileTicketDeletion deletion;
  private final TicketMoves moves;
  private final PromotionBatches batches;
  private final TicketDependencies dependencies;
  private final TodoMerges todoMerges;
  private final TicketReferences references;
  private final ChildRecords<MaintenanceEventDbo> maintenanceEvents;
  private final ChildRecords<TicketMergeDbo> merges;
  private final TicketRefreshes refreshes;
  private final DependencyReviews reviews;
  private final TicketRepairs repairs;
  private final TicketRecoveries recoveries;
  private final ReportImages reportImages;
  private final ChildRecords<TicketKnowledgeContextDbo> knowledgeContexts;

  public TicketGitRepoStorage(Path sourceCheckout, TicketIdGenerator ids, Clock clock,
      IoSupplier<BoardSettingsDbo> defaults) throws IOException {
    this(sourceCheckout, ids, clock, defaults, new TicketDocuments());
  }

  public TicketGitRepoStorage(Path sourceCheckout, TicketIdGenerator ids, Clock clock,
      IoSupplier<BoardSettingsDbo> defaults, TicketDocuments documents) throws IOException {
    this(sourceCheckout, ids, clock, defaults, documents,
        (requested, used, usage) -> Optional.empty());
  }

  public TicketGitRepoStorage(Path sourceCheckout, TicketIdGenerator ids, Clock clock,
      IoSupplier<BoardSettingsDbo> defaults, TicketDocuments documents,
      TicketPromptResponseService.Pricing pricing) throws IOException {
    this(sourceCheckout, ids, defaults, documents, pricing,
        new TicketBoard(sourceCheckout, clock, defaults, documents), null);
    todoMerges.recoverOnOpen();
  }

  private TicketGitRepoStorage(Path checkout, TicketIdGenerator ids,
      IoSupplier<BoardSettingsDbo> defaults, TicketDocuments documents,
      TicketPromptResponseService.Pricing pricing, TicketBoard board, TicketGitRepoStorage live) {
    this.checkout = checkout;
    this.defaults = defaults;
    this.documents = documents;
    this.ids = ids;
    this.pricing = pricing;
    this.board = board;
    stale = live != null && live.displayStale();
    leases = live == null ? new FileTicketLeases(board) : new FileTicketLeases(board, live.leases);
    origins = new ChildRecords<>(board, documents.origins());
    planReceipts = new ChildRecords<>(board, documents.planReceipts());
    recoveries = new TicketRecoveries(this, new ChildRecords<>(board, documents.recoveries()));
    blockerMessages = new BlockerMessages(new ChildRecords<>(board, documents.blockerMessages()));
    batches = new PromotionBatches(board, origins);
    dependencies = new TicketDependencies(board,
        live == null ? board.files() : live.board.files(),
        new ChildRecords<>(board, documents.dependencies()), batches);
    references = new TicketReferences(board, dependencies,
        new ChildRecords<>(board, documents.references()));
    subtasks = new SubtaskService(board, documents);
    core = new FileTickets(board, ids, batches, subtasks,
        new ChildRecords<>(board, documents.ticketTransitions()));
    history = core;
    activities = new ChildRecords<>(board, documents.ticketActivities());
    preparations = new ChildRecords<>(board, documents.preparations());
    healthBatches = new ChildRecords<>(board, documents.healthBatches());
    manualHooks = new ChildRecords<>(board, documents.manualHooks());
    maintenanceEvents = new ChildRecords<>(board, documents.maintenanceEvents());
    merges = new ChildRecords<>(board, documents.merges());
    reviews = new DependencyReviews(core, new ChildRecords<>(board, documents.dependencyReviews()));
    refreshes = new TicketRefreshes(new ChildRecords<>(board, documents.checkoutRefreshes()));
    reportImages = new ReportImages(new ChildRecords<>(board, documents.reportImages()));
    knowledgeContexts = new ChildRecords<>(board, documents.knowledgeContexts());
    attachments = new FileAttachments(board, documents.ticketAttachments());
    comments = new FileComments(board, documents.ticketComments(), attachments);
    design = new FileTicketDesign(board);
    final ChildRecords<TicketPromptRequestDbo> requests = new ChildRecords<>(board,
        documents.promptRequests());
    final FilePromptDiagnostics diagnostics = new FilePromptDiagnostics(
        new ChildRecords<>(board, documents.diagnostics()));
    final ChildRecords<TicketInvalidReplyDbo> invalidReplies =
        new ChildRecords<>(board, documents.invalidReplies());
    final FilePromptResponses responses = new FilePromptResponses(board, requests,
        documents.promptResponses(), diagnostics, pricing, activities, invalidReplies);
    publications = new PublicationFailures(new ChildRecords<>(board, documents.publications()));
    prompts = new FilePromptRequests(board, requests, responses, diagnostics,
        invalidReplies, new ChildRecords<>(board, documents.workFailures()), publications.records());
    retries = new FilePromptRetries(board, prompts, publications,
        new ChildRecords<>(board, documents.retryRequests()));
    promptResponses = responses;
    repairs = new TicketRepairs(this, new ChildRecords<>(board, documents.repairs()), core,
        prompts, retries);
    categories = new FileMemoryCategories(board, documents.ticketCategories());
    if (live != null) {
      categories.pin(live.categories.aliases());
    }
    memories = new FileConnectedMemories(board, documents.ticketMemories());
    final ChildRecords<AiTestDbo> results = new ChildRecords<>(board, documents.aiTests());
    testing = new TicketTesting(defaults, recoveries);
    goals = new FileGoals(board, documents.ticketGoals(), documents.testResponses().folder(),
        results, testing);
    aiTests = new AiTests(results, new ChildRecords<>(board, documents.aiReviews()), merges, goals);
    testResponses = new FileTestResponses(board, goals, documents.testResponses(), attachments,
        dependencies, testing);
    final FileTicketInput interviews = new FileTicketInput(board, documents.interviewRounds(),
        new ChildRecords<>(board, documents.interviewQuestions()), attachments, prompts);
    input = interviews;
    inputQuestions = interviews.questions();
    candidateTests = new CandidateTests(board, this, attachments,
        new ChildRecords<>(board, documents.candidateTickets()),
        new ChildRecords<>(board, documents.candidateGoals()),
        new ChildRecords<>(board, documents.candidateEvents()));
    releases = new FileReleases(board, core, this,
        new ChildRecords<>(board, documents.releaseMembers()));
    board.beforeWrite = releases::requireWritable;
    deletion = new FileTicketDeletion(board, leases, releases, dependencies);
    moves = new TicketMoves(board, this);
    cancellations = new FileTicketCancellations(board, core,
        new ChildRecords<>(board, documents.cancellations()), prompts, retries, diagnostics,
        responses, this::blocker, recoveries, aiTests, new TicketWithdrawals(core, merges));
    todoMerges = new TodoMerges(board, this, core, documents);
  }

  /** Pin one immutable display generation. All commands use the original repository. */
  public TicketGitRepoStorage display() {
    return board.view != null ? this : new TicketGitRepoStorage(checkout, ids, defaults, documents,
        pricing, new TicketBoard(board, defaults, documents, board.cache.view()), this);
  }

  public void onDisplayChange(Runnable signal) {
    board.cache.changed = signal;
  }

  public UUID displayRevision() {
    return (board.view == null ? board.cache.view() : board.view).revision();
  }

  public TicketChange displayChange(TicketId id) {
    return (board.view == null ? board.cache.view() : board.view).require(id).change();
  }

  public Map<TicketId, TicketNotice> displayNotices() {
    return (board.view == null ? board.cache.view() : board.view).notices();
  }

  public UUID displayRevision(TicketId id) {
    final PublishedTickets current = board.view == null ? board.cache.view() : board.view;
    final CachedTicket ticket = current.get(id);
    return ticket == null ? current.revision() : ticket.revision();
  }

  public boolean historyLoaded() {
    return (board.view == null ? board.cache.view() : board.view).loaded();
  }

  /** A search may still show cached matches while some records are missing or stale. */
  public boolean displayIncomplete() {
    final PublishedTickets view = board.view == null ? board.cache.view() : board.view;
    return !view.loaded() || !view.unavailable().isEmpty() || displayStale();
  }

  /** Active tickets followed by archived tickets in descending month order. */
  public List<TicketMetadata> cachedHeaders() {
    return (board.view == null ? board.cache.view() : board.view).headers();
  }

  /** Partial display results may include locally archived tickets before history is complete. */
  public List<TicketId> cachedIds() {
    return (board.view == null ? board.cache.view() : board.view).knownIds();
  }

  /** Known tickets, including a local archive during startup, are immediately readable. */
  public boolean historyLoading(TicketId id) {
    return board.view != null && !board.view.loaded() && board.view.get(id) == null;
  }

  public boolean displayStale() {
    return board.view == null ? board.cache.stale() : stale;
  }

  public boolean retryNeeded(boolean archive) {
    return board.cache.retryNeeded(archive);
  }

  /** Reload unchanged trees too, without blocking writes during a background pass. */
  public void reloadTickets(boolean archive) {
    board.cache.reload(archive);
  }

  public void reconcileActive() {
    board.cache.refresh(true, false, false);
  }

  public void reconcileArchive() {
    board.cache.refresh(false, true, false);
  }

  @FunctionalInterface
  public interface DreamReservation {
    void pin(TicketId id) throws IOException;
  }

  public TicketDbo registerDream(TicketDraft draft, DreamReservation reservation) {
    if (draft.type() != TicketType.DREAMING || !draft.ready()) {
      throw new IllegalArgumentException("Expected a ready Dreaming ticket.");
    }
    return core.createTicket(draft, (ticket, write) -> reservation.pin(ticket.id()));
  }

  public TicketService tickets() {
    return core;
  }

  public boolean yoloEnabled() throws IOException {
    return board.yoloEnabled.get();
  }

  public void allowYoloWhen(IoSupplier<Boolean> enabled) {
    board.yoloEnabled = enabled;
  }

  public void onTestingChange(Predicate<TicketId> capture, Runnable recorded) {
    board.testingListener = ticket -> {
      if (capture.test(ticket)) {
        // Make the new revision visible before an asynchronous publisher can check its cache.
        board.testingRevision = UUID.randomUUID();
        recorded.run();
      }
    };
  }

  public void onWorkflowChange(Consumer<TicketWorkflowChange> listener) {
    board.workflowListener = listener;
  }

  public UUID testingRevision() {
    return board.testingRevision;
  }

  /** Skip a busy board instead of inverting the ticket and knowledge lock order. */
  public boolean checkpoint(IoSupplier<Boolean> operation) throws IOException {
    return board.checkpoint(operation);
  }

  /** Wait without holding catalog or dependency locks. Callers must retry the checkpoint. */
  public boolean awaitIndex(Duration timeout) throws IOException {
    return board.awaitCheckpoint(timeout, () -> board.unfinishedMerge.isEmpty());
  }

  /** Existing read-modify-write operations keep exclusive ownership. */
  public <T> T readConsistently(TicketId id, IoSupplier<T> operation) {
    return board.view == null ? board.at(id, directory -> operation.get()) : readSnapshot(id,
        operation);
  }

  /** Includes child writes that leave the core version unchanged. Only for display caches. */
  public Map<TicketId, UUID> activeRevisions() {
    return board.activeRevisions();
  }

  /** Compose a consistent read using the shared lock. Mutations require exclusive ownership. */
  public <T> T readSnapshot(TicketId id, IoSupplier<T> read) {
    return board.readAt(id, dir -> read.get());
  }

  public TicketMetadata metadata(TicketId id) {
    return board.readAt(id, board::metadata);
  }

  /** Protect both displayed and live private records without waiting on a Git checkpoint. */
  public boolean isYolo(TicketId id) {
    final Path directory = board.files().privateTickets().resolve(id.value());
    final PublishedTickets published = board.view == null ? board.cache.view() : board.view;
    final CachedTicket ticket = published.get(id);
    if (ticket != null && directory.equals(ticket.directory())) {
      return true;
    }
    return board.view == null && board.problems.read(directory,
        () -> board.files().occupied(directory));
  }

  public String description(TicketId id) {
    return board.readAt(id, core::description);
  }

  public OffsetDateTime lastActivity(TicketId id) {
    return board.readAt(id, directory -> board.read(directory.resolve(TicketActivityFile.NAME),
        () -> TicketActivityFile.read(board.files(), directory))
        .orElseGet(() -> board.metadata(directory).created()));
  }

  public void resolveCategoriesWith(MemoryService catalog) throws IOException {
    categories.resolveWith(catalog);
    catalog.attachTickets(this);
  }

  /** Original link identities, including retired spellings, for category impact review. */
  public List<TicketMemoryCategoryDbo> categoryLinks(TicketId ticket) {
    return new ChildRecords<>(board, documents.ticketCategories()).requireAll(ticket);
  }

  /** Read original links without waiting for ticket owners that may need the catalog monitor. */
  public void reviewCategories(CategoryDecision<CategoryUsage> decision) throws IOException {
    if (board.view != null) {
      throw new UnsupportedOperationException("Category decisions require live tickets.");
    }
    final ChildRecords<TicketMemoryCategoryDbo> links =
        new ChildRecords<>(board, documents.ticketCategories());
    board.writes().reviewCategories(board.locations::categoryReviewPaths,
        path -> new CategoryUsage(board.metadata(path), links.requireAll(path)), decision);
  }

  public void migrateCategoryLinks() throws IOException {
    final TicketCategoryMerge migration = new TicketCategoryMerge(board,
        documents.ticketCategories(), Set.of(), categories.aliases());
    reviewCategories(migration::migrate);
  }

  /** Called only within the stable review callback. */
  public boolean mergeCategories(List<CategoryUsage> usage, Set<String> sources,
      IoSupplier<Boolean> prepare) throws IOException {
    return new TicketCategoryMerge(board, documents.ticketCategories(), sources,
        categories.aliases()).apply(usage, prepare);
  }

  public record CategoryUsage(TicketMetadata ticket, List<TicketMemoryCategoryDbo> links) {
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

  public TicketTimeLog timeLog() {
    return board.timeLog();
  }

  public TicketPromptService prompts() {
    return prompts;
  }

  public TicketPromptResponseService promptResponses() {
    return promptResponses;
  }

  /** Publish suggestions with their reply without consuming readiness or changing the step. */
  public void recordClassification(long version, TicketPromptResponseDbo response,
      List<String> selected) {
    final TicketId id = response.ticketId();
    board.at(id, dir -> {
      final TicketPromptRequestDbo request = prompts.find(id, response.id()).orElseThrow();
      if (request.type() != PromptType.TICKET_CLASSIFICATION || !response.successfullyCalled()
          || promptResponses.find(id, response.id()).isPresent()) {
        throw new IllegalStateException("Expected an unanswered classification request.");
      }
      final Set<String> existing = categories.list(id).stream()
          .map(link -> MemoryCategoryName.key(link.categoryId())).collect(Collectors.toSet());
      final List<String> additions = board.metadata(dir).version() == version
          ? selected.stream().filter(name -> !existing.contains(MemoryCategoryName.key(name)))
              .toList() : List.of();
      try (final TicketWrite write = board.writes().begin(id, dir)) {
        promptResponses.stageInitial(write, request.requestedEngine(), response);
        categories.stageInitial(write, id, additions, "Canai", response.timestamp());
        write.update();
      }
      return null;
    });
  }

  /** Saves a new exchange and consumes the ready flag in a single ticket transaction. */
  public TicketPromptRequestDbo startWork(TicketId id, long version, EngineChoice engine,
      RenderedPrompt prompt) {
    return board.at(id, dir -> {
      final TicketMetadata ticket = board.metadata(dir);
      if (ticket.version() != version || ticket.ticketSubState()
          .filter(step -> FilePromptRequests.matchesStep(prompt.type(), step)).isEmpty()
          || ticket.type() == TicketType.TEST_FEATURE && prompt.type() != PromptType.DESIGN
              && prompt.type() != PromptType.TEST_FEATURE
          || ticket.type() != TicketType.TEST_FEATURE && prompt.type() == PromptType.TEST_FEATURE) {
        throw new TicketOptimisticLockingException("The active work step changed.");
      }
      final TicketPromptRequestDbo request = new TicketPromptRequestDbo(id, UUID.randomUUID(),
          prompt.type(), prompt.text(), engine, nextWorkTime(id), prompt.contextRevision());
      try (final TicketWrite write = board.writes().begin(id, dir)) {
        if (prompt.type() == PromptType.CODE_HEALTH) {
          final CodeHealthDbo state = ticket.health().orElseThrow();
          if (state.phase() != CodeHealthDbo.Phase.REVIEW
              || state.consumed() >= state.allowance()) {
            throw new TicketOptimisticLockingException("Review budget is exhausted.");
          }
          final CodeHealthDbo charged = state.toBuilder().consumed(state.consumed() + 1).build();
          write.yaml("ticket.yml", ticket.toBuilder().health(Optional.of(charged))
              .ready(false).version(Math.incrementExact(version)).build());
        } else {
          board.stageReadiness(write, dir, false);
        }
        prompts.stageInitial(write, id, List.of(new TicketPromptAttempt(request, Optional.empty())));
        if (prompt.suppliedKnowledge().isPresent() || !prompt.knowledgeRevisions().isEmpty()) {
          knowledgeContexts.stage(write, new TicketKnowledgeContextDbo(id, request.id(),
              prompt.knowledgeRevisions(), prompt.suppliedKnowledge()), Optional.empty());
        }
        write.update();
      }
      return request;
    });
  }

  /** Reserve the attempt before submission. Never expose a transient automatic failure. */
  public TicketPromptRequestDbo startCorrection(TicketInvalidReplyDbo failure,
      Optional<TicketDiagnosticDbo> automatic, String message) {
    final TicketId id = failure.ticketId();
    return board.at(id, dir -> {
      final UUID exchange = failure.id();
      final TicketMetadata current = board.metadata(dir);
      final TicketPromptRequestDbo prior = prompts.find(id, exchange).orElseThrow();
      if (!prior.correctable() || automatic.isPresent() && (prior.correctionOf().isPresent()
          || current.version() != failure.ticketVersion() || !currentReply(id, exchange))
          || automatic.isEmpty() && currentRetry(id).filter(retry -> retry.id().equals(exchange))
              .flatMap(TicketRetryDbo::guidance).isEmpty()) {
        throw new TicketOptimisticLockingException("The reply to correct has changed.");
      }
      final UUID original = prior.correctionOf().orElse(exchange);
      final TicketPromptRequestDbo request = prior.toBuilder().id(UUID.randomUUID())
          .correctionOf(Optional.of(original)).message(message).timestamp(nextWorkTime(id)).build();
      final Optional<TicketKnowledgeContextDbo> context = knowledgeContexts.find(id, original);
      try (final TicketWrite write = board.writes().begin(id, dir)) {
        if (automatic.isPresent()) {
          prompts.stageInvalid(write, failure, automatic.get());
        }
        board.stageReadiness(write, dir, false);
        prompts.stageInitial(write, id,
            List.of(new TicketPromptAttempt(request, Optional.empty())));
        if (context.isPresent()) {
          final TicketKnowledgeContextDbo saved = context.get();
          knowledgeContexts.stage(write, new TicketKnowledgeContextDbo(id, request.id(),
              saved.revisions(), saved.supplied()), Optional.empty());
        }
        write.update();
      }
      return request;
    });
  }

  private OffsetDateTime nextWorkTime(TicketId id) {
    final OffsetDateTime next = prompts.nextTime(id);
    return input.history(id).stream().flatMap(round -> round.resumedAt().stream())
        .filter(time -> !time.isBefore(next)).max(OffsetDateTime::compareTo)
        .map(time -> time.plusNanos(1)).orElse(next);
  }

  public Optional<UUID> pausedExchange(TicketId id) {
    return board.readAt(id, dir -> {
      final TicketMetadata ticket = board.metadata(dir);
      if (ticket.status() != TicketStatus.RUNNING || ticket.ready()) {
        return Optional.empty();
      }
      return prompts.latestForStep(id).filter(this::inCurrentStep)
          .flatMap(TicketPromptExchange::response).filter(TicketPromptExchange.Response::paused)
          .map(TicketPromptExchange.Response::id);
    });
  }

  public void resumePaused(TicketId id, long version, UUID exchange) {
    board.at(id, dir -> {
      if (board.metadata(dir).version() != version || pausedExchange(id).filter(exchange::equals)
          .isEmpty() || leases.current(id).flatMap(lease -> lease.agent()).isPresent()
          || blocker(id).isPresent()) {
        throw new TicketOptimisticLockingException("This step is no longer paused or still busy.");
      }
      try (final TicketWrite write = board.writes().begin(id, dir)) {
        board.stageReadiness(write, dir, true);
        write.update();
      }
      return null;
    });
  }

  public boolean humanCommentsAllowed(TicketId id) {
    return board.readAt(id, dir -> board.metadata(dir).status() != TicketStatus.RUNNING
        || blocker(id).isPresent() || cancellations.current(id)
            .filter(job -> job.state() != State.RUNNING).isPresent());
  }

  public Optional<TicketBlocker> blocker(TicketId id) {
    return board.readAt(id, dir -> repairs.handling(id)
        ? Optional.empty() : workBlocker(id));
  }

  Optional<TicketBlocker> workBlocker(TicketId id) {
    return board.readAt(id, dir -> aiTests.blocker(board.metadata(dir))
        .or(() -> input.current(id).map(round -> new TicketBlocker(Kind.INTERVIEW, round.id())))
        .or(() -> prompts.currentInvalidReply(id)
            .map(failure -> new TicketBlocker(Kind.INVALID_REPLY, failure.id())))
        .or(() -> prompts.currentExecutionFailure(id).filter(this::inCurrentStep)
            .map(exchange -> publications.latest(id, exchange.request().id()))
            .filter(attempt -> !board.metadata(dir).ready() || retry(id, attempt)
                .filter(item -> item.ticketVersion() == board.metadata(dir).version())
                .filter(TicketRetryDbo::automatic).isEmpty())
            .map(attempt -> new TicketBlocker(Kind.EXECUTION_ERROR, attempt))));
  }

  boolean currentReply(TicketId id, UUID exchange) {
    return prompts.latestForStep(id).filter(item -> item.request().id().equals(exchange))
        .filter(this::inCurrentStep).flatMap(TicketPromptExchange::response)
        .filter(TicketPromptExchange.Response::successfullyCalled).isPresent();
  }

  private boolean inCurrentStep(TicketPromptExchange exchange) {
    final TicketId id = exchange.request().ticketId();
    final List<TicketTransitionDbo> changes = history.transitions(id);
    final OffsetDateTime entered = changes.isEmpty() ? metadata(id).created()
        : changes.getLast().entered();
    return !exchange.request().timestamp().isBefore(entered);
  }

  public void addHumanComment(TicketId id, long version, String user, String text,
      List<TicketAttachmentUpload> uploads) {
    if (text.isBlank() && uploads.isEmpty()) {
      throw new InvalidFeedbackField("comment", "Enter a comment or choose an attachment.");
    }
    board.at(id, dir -> {
      if (board.metadata(dir).version() != version || !humanCommentsAllowed(id)) {
        throw new TicketOptimisticLockingException("The ticket no longer accepts this comment.");
      }
      return comments.add(id, user, text, Optional.of(TicketCommentDbo.AuthorType.HUMAN), uploads);
    });
  }

  public Optional<TicketRetryDbo> retry(TicketId id, UUID exchange) {
    return retries.find(id, exchange);
  }

  public Optional<TicketRetryDbo> currentRetry(TicketId id) {
    return retries.current(id);
  }

  /** Includes queued and automatic retries, but not the initial run or interview resumes. */
  public long currentStepRetryCount(TicketId id) {
    return readSnapshot(id, () -> {
      final List<TicketTransitionDbo> changes = history.transitions(id);
      return retries.countAfter(id, changes.isEmpty() ? 0 : changes.getLast().ticketVersion());
    });
  }

  // Publish the failure and retry together, without a pause or a Needs input notification.
  void queueAutomaticRetry(TicketWorkFailureDbo failure, TicketDiagnosticDbo diagnostic,
      int number) {
    final TicketId id = failure.ticketId();
    board.at(id, dir -> {
      final TicketPromptExchange.Request request =
          prompts.latestForStep(id).orElseThrow().request();
      try (final TicketWrite write = board.writes().begin(id, dir)) {
        final long version = board.stageReadiness(write, dir, true);
        prompts.stageWorkFailure(write, failure, Optional.of(diagnostic));
        retries.stage(write, id, failure.id(), version, request.type(), Optional.of(number));
        write.update();
      }
      return null;
    });
  }

  public TicketRetryDbo retryInvalidReply(TicketId id, long version, UUID exchange) {
    return retryInvalidReply(id, version, exchange, "");
  }

  public TicketRetryDbo retryInvalidReply(TicketId id, long version, UUID exchange,
      String confirmation) {
    return retryInvalidReply(id, version, exchange, confirmation, Optional.empty());
  }

  public TicketRetryDbo retryInvalidReply(TicketId id, long version, UUID exchange,
      String confirmation, Optional<String> guidance) {
    if (guidance.filter(text -> !EvidenceText.withoutCredentials(text).equals(text)).isPresent()) {
      throw new InvalidFeedbackField("guidance", "Remove credentials from the instructions.");
    }
    if (guidance.filter(String::isBlank).isPresent()) {
      throw new InvalidFeedbackField("guidance", "Enter instructions for correcting the reply.");
    }
    return board.at(id, dir -> currentRetry(id)
        .filter(retry -> retry.id().equals(exchange) && retry.ticketVersion() == version + 1
            && retry.guidance().equals(guidance) && retry.implementationInstructions().isEmpty())
        .orElseGet(() -> {
          requireFailure(id, version, exchange);
          final TicketPromptRequestDbo request = prompts.find(id, exchange).orElseThrow();
          if (metadata(id).ready() || guidance.isPresent() && !request.correctable()) {
            throw new TicketOptimisticLockingException("This reply cannot be corrected.");
          }
          return recoveries.retry(id, exchange, confirmation,
              () -> retries.queue(request, guidance, Optional.empty()));
        }));
  }

  public boolean canRetryImplementation(TicketMetadata ticket, UUID exchange) {
    return ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().IMPLEMENTING::equals)
        .isPresent() && ticket.type().implementation()
        && prompts.find(ticket.id(), exchange).filter(item -> item.type().integratesTesting())
            .isPresent()
        && (ticket.type() != TicketType.SEQUENTIAL
            || subtasks.progress(ticket.id()).failure().isEmpty())
        && merges.find(ticket.id(), TicketMergeDbo.key(ticket.id()))
            .filter(merge -> merge.publicationIteration()
                .filter(iteration -> iteration == ticket.responseVersion() + 1).isPresent())
            .filter(merge -> merge.verified().isPresent() || merge.reviewOnly()).isEmpty();
  }

  public TicketRetryDbo retryImplementation(TicketId id, long version, UUID exchange,
      String confirmation, String instructions) {
    if (instructions.isBlank()) {
      throw new InvalidFeedbackField("instructions", "Enter instructions for the implementation.");
    }
    if (!EvidenceText.withoutCredentials(instructions).equals(instructions)) {
      throw new InvalidFeedbackField("instructions", "Remove credentials from the instructions.");
    }
    return board.at(id, dir -> {
      final TicketMetadata ticket = board.metadata(dir);
      if (ticket.version() != version || ticket.ready() || !canRetryImplementation(ticket, exchange)
          || blocker(id).filter(item -> item.reference().equals(exchange)
              && (item.kind() == Kind.INVALID_REPLY || item.kind() == Kind.EXECUTION_ERROR))
              .isEmpty()) {
        throw new TicketOptimisticLockingException("The failed implementation changed.");
      }
      final TicketPromptRequestDbo request = prompts.find(id, exchange).orElseThrow();
      return recoveries.retry(id, exchange, confirmation,
          () -> retries.queue(request, Optional.empty(), Optional.of(instructions)));
    });
  }

  public void reviseImplementation(TicketId id, AiTestReview review, AiTestReview.Revision edit) {
    review.decide(this, core, goals, id, Optional.of(edit));
  }

  public void confirmManualTest(TicketId id, AiTestReview review, boolean confirmed) {
    if (!confirmed) {
      throw new IllegalArgumentException("Confirm merging with failed AI tests.");
    }
    review.decide(this, core, goals, id, Optional.empty());
  }

  public TicketRetryDbo retryExecution(TicketId id, long version, UUID exchange) {
    return retryExecution(id, version, exchange, "");
  }

  public TicketRetryDbo retryExecution(TicketId id, long version, UUID exchange,
      String confirmation) {
    return board.at(id, dir -> {
      if (board.metadata(dir).version() != version || blocker(id)
          .filter(item -> item.kind() == Kind.EXECUTION_ERROR && item.reference().equals(exchange))
          .isEmpty()) {
        throw new TicketOptimisticLockingException("The failed operation changed.");
      }
      if (board.metadata(dir).type() == TicketType.SEQUENTIAL
          && subtasks.progress(id).failure().filter(exchange::equals).isPresent()) {
        decideSubtask(id, version, exchange, Decision.RETRY, 0);
        return retry(id, exchange).orElseThrow();
      }
      return recoveries.retry(id, exchange, confirmation, () -> queueExecution(id, exchange));
    });
  }

  public void decideSubtask(TicketId id, long version, UUID exchange, Decision decision,
      int count) {
    board.at(id, dir -> {
      final SubtaskProgressDbo state = subtasks.progress(id);
      if (board.metadata(dir).version() != version || board.metadata(dir).ready()
          || !state.failure().equals(Optional.of(exchange)) || blocker(id)
              .filter(item -> item.kind() == Kind.EXECUTION_ERROR
                  && item.reference().equals(exchange)).isEmpty()) {
        throw new TicketOptimisticLockingException("Review the current subtask failure.");
      }
      final SubtaskWorkflow workflow = new SubtaskWorkflow(subtasks.names(id).lines().toList());
      final SubtaskProgressDbo next = workflow.decide(state, decision, count);
      final PromptType operation = prompts.find(id, exchange).orElseThrow().type();
      try (final TicketWrite write = board.writes().begin(id, dir)) {
        final long queued = board.stageReadiness(write, dir, true);
        subtasks.stage(write, state, next);
        retries.stage(write, id, exchange, queued, operation);
        write.update();
      }
      return null;
    });
  }

  private TicketRetryDbo queueExecution(TicketId id, UUID exchange) {
    final Optional<TicketPublicationDbo> publication = publications.records().find(id, exchange);
    if (publication.isPresent()) {
      final TicketPublicationDbo failure = publication.orElseThrow();
      final PromptType type = prompts.find(id, failure.exchange()).orElseThrow().type();
      return publications.queue(failure, type);
    }
    return retries.queue(prompts.find(id, exchange).orElseThrow());
  }

  public Optional<String> executionExplanation(TicketId id, UUID exchange) {
    return prompts.workFailure(id, exchange).map(TicketWorkFailureDbo::explanation)
        .or(() -> promptResponses.find(id, exchange).map(TicketPromptResponseDbo::message));
  }

  public void recordWorkFailure(TicketWorkFailureDbo failure) {
    recordWorkFailure(failure, Optional.empty());
  }

  public void recordWorkFailure(TicketWorkFailureDbo failure,
      Optional<TicketDiagnosticDbo> diagnostic) {
    prompts.recordWorkFailure(failure, diagnostic);
  }

  public void restartAttempt(TicketId id, long version) {
    restartAttempt(id, version, Optional.empty());
  }

  public void restartAttempt(TicketRefreshDbo attempt) {
    restartAttempt(attempt.ticketId(), attempt.ticketVersion(), Optional.of(attempt));
  }

  private void restartAttempt(TicketId id, long version, Optional<TicketRefreshDbo> attempt) {
    board.at(id, dir -> {
      final TicketDbo ticket = core.find(id).orElseThrow();
      if (ticket.version() != version || ticket.status() != TicketStatus.RUNNING
          || leases.current(id).isPresent() || repairs.pending(id).isPresent()
          || ticket.ticketSubState().filter(step ->
          step == TicketStatus.RUNNING.substate().DESIGNING
              || step == TicketStatus.RUNNING.substate().IMPLEMENTING
              || step == TicketStatus.RUNNING.substate().MERGING).isEmpty()) {
        throw new TicketOptimisticLockingException("Check the current ticket before refreshing.");
      }
      final Optional<TicketMergeDbo> previous = merges.find(id, TicketMergeDbo.key(id));
      attempt.ifPresent(refreshes::requirePending);
      core.restart(ticket, (saved, write) -> {
        if (attempt.isPresent()) {
          refreshes.stageRestart(write, attempt.orElseThrow());
        }
        if (previous.flatMap(TicketMergeDbo::reworkExchange).isPresent()) {
          merges.stage(write, previous.get().toBuilder().reworkExchange(Optional.empty()).build(),
              previous);
        }
      });
      return null;
    });
  }

  public TicketDbo beginIntegration(TicketDbo next, TicketMergeDbo merge) {
    return beginIntegration(next, merge, List.of());
  }

  public TicketDbo beginIntegration(TicketDbo next, TicketMergeDbo merge,
      List<ReportScreenshot> images) {
    return beginIntegration(next, merge, images, List.of(), Optional.empty(), Optional.empty());
  }

  TicketDbo beginIntegration(TicketDbo next, TicketMergeDbo merge,
      List<ReportScreenshot> images,
      Optional<TicketWorkFailureDbo> automaticRework, Optional<TicketDiagnosticDbo> diagnostic) {
    return beginIntegration(next, merge, images, List.of(), automaticRework, diagnostic);
  }

  public TicketDbo beginIntegration(TicketDbo next, TicketMergeDbo merge,
      List<ReportScreenshot> images, List<AiTestDbo> evidence) {
    return beginIntegration(next, merge, images, evidence, Optional.empty(), Optional.empty());
  }

  private TicketDbo beginIntegration(TicketDbo next, TicketMergeDbo merge,
      List<ReportScreenshot> images, List<AiTestDbo> evidence,
      Optional<TicketWorkFailureDbo> automaticRework, Optional<TicketDiagnosticDbo> diagnostic) {
    if (!next.id().equals(merge.ticketId())) {
      throw new IllegalArgumentException("Wrong merge ticket.");
    }
    final boolean failed = evidence.stream().anyMatch(item ->
        item.verdict() == AiTestDbo.Verdict.FAILED);
    final TicketDbo saved = core.saveWithChildren(next, (ticket, write) -> {
      merges.stage(write, merge, Optional.empty());
      aiTests.stage(write, evidence);
      if (failed) {
        timeLog().stage(write, ticket.id(), ticket.version(), board.now(), Phase.NEEDS_INPUT);
      }
      for (final ReportScreenshot image : images) {
        reportImages.stage(write, ticket.id(), merge.screenshotExchange().orElseThrow(), image);
      }
      if (automaticRework.isPresent()) {
        prompts.stageWorkFailure(write, automaticRework.orElseThrow(), diagnostic);
        merges.stage(write, merge.toBuilder().id(TicketMergeDbo.automaticReworkKey(ticket.id()))
            .build(), Optional.empty());
      }
    });
    if (!saved.ready() && failed) {
      board.workflowChanged(new TicketWorkflowChange.Failure(saved.id(),
          merge.implementation().orElseThrow().exchange()));
    }
    return saved;
  }

  public boolean reviewOnly(TicketId id, int iteration) {
    return reviewEvidence(id, iteration).filter(TicketMergeDbo::reviewOnly).isPresent();
  }

  public Optional<TicketMergeDbo> tested(TicketId id, int iteration) {
    return reviewEvidence(id, iteration).filter(merge -> merge.verified().isPresent());
  }

  public Optional<TicketMergeDbo> reviewEvidence(TicketId id, int iteration) {
    if (iteration < 1) {
      return Optional.empty();
    }
    return merges.find(id, TicketMergeDbo.testedKey(id, iteration))
        .or(() -> metadata(id).status() == TicketStatus.TEST
            && metadata(id).responseVersion() == iteration
            ? merges.find(id, TicketMergeDbo.key(id)).filter(merge -> merge.verified().isPresent())
            : Optional.empty())
        .filter(merge -> merge.verified().isPresent() || merge.reviewOnly());
  }

  public TicketDbo decideMaintenance(TicketDbo next, UUID round, MaintenanceEventDbo.Phase phase,
      String answer) {
    return decidePlan(next, round, Optional.of(phase), answer);
  }

  public TicketDbo decideYolo(TicketDbo next, UUID round, String answer) {
    return decidePlan(next, round, Optional.empty(), answer);
  }

  private TicketDbo decidePlan(TicketDbo next, UUID round,
      Optional<MaintenanceEventDbo.Phase> phase, String answer) {
    return board.at(next.id(), directory -> {
      final TicketInputDbo review = input.current(next.id())
          .filter(item -> (phase.isPresent() ? item.maintenanceReview() : item.yoloReview())
              && item.id().equals(round)
              && item.ticketVersion() == next.version() && !item.readyToResume())
          .orElseThrow(() -> new TicketOptimisticLockingException("Plan review changed."));
      final TicketInputQuestionDbo question = inputQuestions.list(next.id(), round).getFirst();
      final FileTickets.InitialChildren decision = (saved, write) -> {
        final TicketInputDbo resumed = review.toBuilder().ticketVersion(saved.version())
            .state(TicketInputDbo.State.RESUMED).resumedAt(Optional.of(board.now())).build();
        final TicketWrite.Staged header =
            write.child(documents.interviewRounds().folder(), round);
        documents.interviewRounds().stage(header, resumed, Optional.of(review));
        final Path folder = directory.resolve(documents.interviewRounds().folder())
            .resolve(round.toString()).resolve(documents.interviewQuestions().folder())
            .resolve(question.id().toString());
        documents.interviewQuestions().stage(write.at(folder),
            question.toBuilder().answer(Optional.of(answer)).build(), Optional.of(question));
      };
      if (phase.isEmpty()) {
        return core.saveWithChildren(next, decision);
      }
      return saveMaintenance(next, review.originatingExchange().orElseThrow(), phase.orElseThrow(),
          answer, decision);
    });
  }

  public TicketDbo advanceMaintenance(TicketDbo next, UUID plan,
      MaintenanceEventDbo.Phase phase, String detail) {
    return saveMaintenance(next, plan, phase, detail, (ticket, write) -> {});
  }

  private TicketDbo saveMaintenance(TicketDbo next, UUID plan, MaintenanceEventDbo.Phase phase,
      String detail, FileTickets.InitialChildren related) {
    next.maintenance().orElseThrow();
    return core.saveWithChildren(next, (saved, write) -> {
      final MaintenanceEventDbo event = new MaintenanceEventDbo(saved.id(), UUID.randomUUID(),
          plan, saved.version(), saved.responseVersion(), board.now(), phase, detail);
      maintenanceEvents.stage(write, event, Optional.empty());
      related.stage(saved, write);
    });
  }

  public Path yoloWorkspace(TicketId id) {
    return board.at(id, directory -> {
      if (!directory.startsWith(board.files().privateTickets())) {
        throw new IllegalArgumentException("Expected a private YOLO ticket.");
      }
      final Path workspace = board.files().local().resolve("runs").resolve(id.value())
          .resolve("workspace");
      board.files().createDirectories(workspace);
      return workspace;
    });
  }

  void acceptYolo(TicketDbo ticket) {
    final TicketId id = ticket.id();
    board.at(id, directory -> {
      if (leases.current(id).isPresent()) {
        throw new TicketOptimisticLockingException("Wait for the worker to finish.");
      }
      core.acceptYolo(ticket, dependencies.list(id));
      return null;
    });
  }

  public TicketDbo acceptHealthBatch(TicketDbo next, UUID exchange) {
    final HealthBatchDbo batch = new HealthBatchDbo(next.id(), exchange,
        next.health().orElseThrow().completed());
    return core.saveWithChildren(next, (ticket, write) -> {
      healthBatches.stage(write, batch, Optional.empty());
      if (ticket.health().orElseThrow().paused()) {
        timeLog().stage(write, ticket.id(), ticket.version(), board.now(), Phase.PAUSED);
      }
    });
  }

  public TicketDbo beginManualTest(TicketDbo current) {
    return beginManualTest(current, Optional.empty());
  }

  public TicketDbo beginManualTest(TicketDbo current, Optional<String> knowledgeNotice) {
    final TicketId id = current.id();
    final TicketMergeDbo verified = merges.find(id, TicketMergeDbo.key(id))
        .filter(merge -> merge.verified().isPresent() || merge.reviewOnly()).orElseThrow();
    final TicketDbo testing = current.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).ready(false).build();
    return core.saveWithChildren(testing, (ticket, write) ->
        merges.stage(write, verified.toBuilder().knowledgeNotice(knowledgeNotice)
            .id(TicketMergeDbo.testedKey(id, ticket.responseVersion())).build(), Optional.empty()));
  }

  public TicketDbo finishDesign(TicketDbo running, String text) {
    final TicketDbo implementing = running.toBuilder().ready(true)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build();
    return core.saveWithChildren(implementing, (saved, write) -> FileTicketDesign.stage(write, text));
  }

  public TicketDbo archiveInvalidReply(TicketId id, long version, UUID exchange) {
    return board.at(id, dir -> {
      if (metadata(id).responseVersion() > 0 || metadata(id).releaseCandidate().isPresent()) {
        throw new TicketOptimisticLockingException("This work must be resolved before archiving.");
      }
      final TicketInvalidReplyDbo failure = requireFailure(id, version, exchange);
      final TicketDbo ticket = core.find(id).orElseThrow();
      return core.archiveFailedRun(ticket,
          new FailedRun(failure.id(), ticket.ticketSubState().orElseThrow()));
    });
  }

  private TicketInvalidReplyDbo requireFailure(TicketId id, long version, UUID exchange) {
    if (input.current(id).isPresent()) {
      throw new TicketOptimisticLockingException("The ticket is waiting for an answer.");
    }
    return prompts.currentInvalidReply(id)
        .filter(failure -> failure.id().equals(exchange) && metadata(id).version() == version)
        .orElseThrow(() -> new TicketOptimisticLockingException("The failed operation changed."));
  }

  /** Publishes the initial ticket and the submitted child records in one directory move. */
  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId) {
    return register(draft, categoryIds, goalTexts, uploads, userId, List.of());
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts) {
    return register(draft, categoryIds, goalTexts, uploads, userId, attempts, Optional.empty());
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts,
      Optional<Origin> origin) {
    return register(draft, categoryIds, goalTexts, uploads, userId, attempts, origin, List.of());
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts,
      Optional<Origin> origin, List<TicketId> dependsOn) {
    return register(draft, categoryIds, goalTexts, uploads, userId, attempts, origin, dependsOn,
        Optional.empty());
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts,
      Optional<Origin> origin, List<TicketId> dependsOn, Optional<RecoveryRequest> recovery) {
    return register(draft, categoryIds, goalTexts, uploads, userId, attempts, origin, dependsOn,
        recovery, ignored -> {});
  }

  /** Record the actual reserved ID before the ticket can become visible. */
  @FunctionalInterface
  public interface Allocation {
    void record(TicketId id) throws IOException;
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts,
      Optional<Origin> origin, List<TicketId> dependsOn, Optional<RecoveryRequest> recovery,
      Allocation allocation) {
    return register(draft, categoryIds, goalTexts, uploads, userId, attempts, origin, dependsOn,
        recovery, allocation, List.of());
  }

  public TicketDbo register(TicketDraft draft, List<String> categoryIds, List<String> goalTexts,
      List<TicketAttachmentUpload> uploads, String userId, List<TicketPromptAttempt> attempts,
      Optional<Origin> origin, List<TicketId> dependsOn, Optional<RecoveryRequest> recovery,
      Allocation allocation, List<TicketId> see) {
    if (recovery.isPresent() && (origin.isPresent()
        || draft.type() != TicketType.MAINTENANCE && draft.type() != TicketType.IMPLEMENTATION)) {
      throw new IllegalArgumentException("Choose Maintenance or Implementation for recovery.");
    }
    if (draft.ready() && origin.flatMap(Origin::batch).isPresent()) {
      throw new IllegalArgumentException("Promoted tickets must start unready.");
    }
    if (draft.releaseCandidate().isPresent() && !dependsOn.isEmpty()) {
      throw new IllegalArgumentException("Release candidates cannot have prerequisites.");
    }
    synchronized (dependencies) {
      final FileTickets.InitialChildren children = (ticket, write) -> {
        stageContent(ticket, write, categoryIds, goalTexts, uploads, userId, dependsOn,
            origin.flatMap(Origin::batch));
        if (origin.isPresent()) {
          final Origin source = origin.orElseThrow();
          origins.stage(write, new TicketOriginDbo(ticket.id(), source.proposal(),
              source.investigation(), source.batch(), source.creation()), Optional.empty());
        }
        prompts.stageInitial(write, ticket.id(), attempts);
        if (recovery.isPresent()) {
          recoveries.stage(write, recovery.get(), ticket.id());
        }
        allocation.record(ticket.id());
        references.initial(see).stage(ticket.id(), write);
      };
      if (recovery.isEmpty()) {
        return core.createTicket(draft, children);
      }
      final RecoveryRequest request = recovery.orElseThrow();
      return readConsistently(request.original(), () -> {
        recoveries.requireCurrent(request);
        if (dependsOn.contains(request.original())) {
          throw new IllegalArgumentException("Recovery cannot wait for the blocked ticket.");
        }
        return core.createTicket(draft, children);
      });
    }
  }

  private void stageContent(TicketDbo ticket, TicketWrite write, List<String> categoryIds,
      List<String> goalTexts, List<TicketAttachmentUpload> uploads, String user,
      List<TicketId> dependsOn, Optional<UUID> batch) throws IOException {
    dependencies.validate(ticket.id(), dependsOn, batch);
    dependencies.stage(write, ticket.id(), List.of(), dependsOn);
    categories.stageInitial(write, ticket.id(), categoryIds, user, ticket.created());
    goals.stageInitial(write, ticket.id(), goalTexts, user, ticket.created());
    attachments.stageInitial(write, ticket.id(), uploads, user, ticket.created());
  }

  TicketDbo registerMerge(MergeReview review, TicketDraft draft, String user,
      FileTickets.InitialChildren receipt) {
    // Already separated. Passing the descriptions through the editor parser would strip
    // whitespace and normalize line endings in the original instructions.
    final Optional<SubtaskList> plan = review.sequential()
        ? Optional.of(new SubtaskList(draft.text(), String.join("\n", review.names())))
        : Optional.empty();
    final List<TicketAttachmentUpload> uploads = attachments.transfers(review.attachments());
    return core.createTicket(draft, UnaryOperator.identity(), (ticket, write) -> {
      stageContent(ticket, write, review.categories(), review.goals(), uploads, user,
          review.external(), Optional.empty());
      receipt.stage(ticket, write);
    }, plan);
  }

  public BoardSettingsDbo ticketDefaults() throws IOException {
    return defaults.get();
  }

  public record Origin(UUID investigation, UUID proposal, Optional<UUID> batch,
                       Optional<UUID> creation) {
    public Origin(UUID investigation, UUID proposal, Optional<UUID> batch) {
      this(investigation, proposal, batch, Optional.empty());
    }

    public Origin(UUID investigation, UUID proposal) {
      this(investigation, proposal, Optional.empty());
    }
  }

  Children mergeChildren(TicketId id) {
    // Display lists tolerate damaged rows. Merging must never omit one silently.
    categoryLinks(id);
    new ChildRecords<>(board, documents.ticketGoals()).requireAll(id);
    attachments.requireComplete(id);
    return children(id);
  }

  public Children children(TicketId id) {
    return board.readAt(id, directory -> new Children(
        categories.list(id).stream().sorted(Comparator.comparing(TicketMemoryCategoryDbo::id))
            .toList(),
        goals.list(id, false),
        attachments.list(id).stream().filter(file -> file.target().isEmpty())
            .sorted(Comparator.comparing(TicketAttachmentDbo::id)).toList(), dependencies.list(id)));
  }

  /** Use the editor's locks, revisions and journal without touching goals or attachments. */
  public boolean editBacklog(BacklogChange change, PlanReceiptDbo receipt, String childrenRevision,
      String user) {
    synchronized (dependencies) {
      final TicketId id = change.ticket();
      return readConsistently(id, () -> {
        final TicketDbo ticket = core.find(id).orElseThrow();
        final Children before = children(id);
        final SetPriorityAction priority = new SetPriorityAction();
        if (!receipt.ticketId().equals(id) || !priority.isAvailable(ticket.metadata())
            || ticket.version() != receipt.version() || !before.revision().equals(childrenRevision)
            || ticket.type() != TicketType.IMPLEMENTATION
            && ticket.type() != TicketType.TEST_FEATURE
            && ticket.type() != TicketType.MAINTENANCE) {
          throw new TicketOptimisticLockingException("The ticket changed after review.");
        }
        final TicketDbo updated = change.priority().isEmpty() ? ticket
            : priority.apply(ticket, change.priority());
        final List<String> names = before.categories().stream()
            .map(TicketMemoryCategoryDbo::categoryId).toList();
        final List<String> selected = change.categories(names);
        final List<TicketId> required = change.dependencies(before.dependsOn());
        if (updated.equals(ticket) && names.equals(selected) && required.equals(before.dependsOn())) {
          return false;
        }
        if (change.addDependencies().stream().anyMatch(link -> metadata(link).type() == TicketType.YOLO)
            || !categories.aliases().selection(selected).equals(selected)) {
          throw new IllegalArgumentException("Review changed categories or prerequisites.");
        }
        dependencies.validate(id, required);
        final List<TicketMemoryCategoryDbo> links = categories.originals(id);
        core.saveWithChildren(updated, (saved, write) -> {
          dependencies.stage(write, id, before.dependsOn(), required);
          if (!names.equals(selected)) {
            categories.stageEdits(write, id, selected, links, user, board.now());
          }
          planReceipts.stage(write, receipt, Optional.empty());
        });
        return true;
      });
    }
  }

  public TicketDbo edit(TicketId id, Edit edit) {
    synchronized (dependencies) {
      dependencies.validate(id, edit.dependsOn());
      return saveEdit(id, edit, references.initial(List.of()));
    }
  }

  public TicketDbo edit(TicketId id, Edit edit, List<TicketId> expected, List<TicketId> see) {
    synchronized (dependencies) {
      dependencies.validate(id, edit.dependsOn());
      return saveEdit(id, edit, references.prepare(id, expected, see));
    }
  }

  private TicketDbo saveEdit(TicketId id, Edit edit, TicketReferences.Change change) {
    return core.edit(id, edit.version(), edit.draft(), () -> {
      final Children previous = children(id);
      if (!previous.revision().equals(edit.childrenRevision())) {
        throw new TicketOptimisticLockingException("The ticket contents changed.");
      }
      final List<TicketMemoryCategoryDbo> links = categories.originals(id);
      final Set<UUID> withHistory = goals.withHistory(id, previous.goals());
      final List<TicketAttachmentDbo> existingFiles = attachments.list(id);
      return (ticket, write) -> {
        final OffsetDateTime now = board.now();
        dependencies.stage(write, id, previous.dependsOn(), edit.dependsOn());
        categories.stageEdits(write, id, edit.categories(), links,
            edit.user(), now);
        goals.stageEdits(write, id, edit.goals(), previous.goals(), withHistory, edit.user(), now);
        attachments.stageEdits(write, id, edit.uploads(), existingFiles,
            edit.retainedAttachments(), edit.user(), now);
        change.stage(id, write);
      };
    });
  }

  public record Edit(long version, String childrenRevision, TicketDraft draft,
                     List<String> categories, List<TicketGoalEdit> goals,
                     List<TicketAttachmentUpload> uploads, Set<UUID> retainedAttachments,
                     String user, List<TicketId> dependsOn) {
  }

  public record Children(List<TicketMemoryCategoryDbo> categories,
                         List<TicketTestableGoalDbo> goals,
                         List<TicketAttachmentDbo> attachments, List<TicketId> dependsOn) {
    public String revision() throws IOException {
      return reviewRevision(this);
    }
  }

  static String reviewRevision(Object value) throws IOException {
    try {
      return HexFormat.of().formatHex(
          MessageDigest.getInstance("SHA-256").digest(TicketYaml.bytes(value)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }

  /**
   * Rebuilds the location index after an external checkout, merge or manual recovery.
   */
  public void refresh() {
    synchronized (dependencies) {
      board.refresh();
    }
  }

  @Override
  public List<Problem> problems() {
    return new TicketIntegrity(this, board).inspect();
  }

  /** Called before taking the knowledge lock so ongoing ticket reads can finish. */
  public boolean withStableMemoryLinks(IoSupplier<Boolean> change) throws IOException {
    return board.awaitCheckpoint(Duration.ofSeconds(2), change);
  }

  /** Checks both stable IDs and legacy filenames, including archived ticket links. */
  public boolean referencesMemory(UUID entry, String filename) {
    return board.indexed(() -> board.locations.allIds().stream()
        .anyMatch(id -> memories.list(id).stream().anyMatch(link ->
            link.memoryId().equals(entry.toString()) || link.memoryId().equals(filename))));
  }

  public List<Problem> unresolvedMemories(MemoryService catalog) {
    return new TicketIntegrity(this, board).unresolved(catalog);
  }
}

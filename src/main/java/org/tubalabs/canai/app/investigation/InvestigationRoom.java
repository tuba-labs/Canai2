package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.AgentUpgradeRequired;
import org.tubalabs.canai.app.agent.RunDetached;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.DreamSnapshot;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.InvestigationHistory;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationPromotion;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Review;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.InvestigationTicket;
import org.tubalabs.canai.board.investigation.KnowledgeDecisionDbo;
import org.tubalabs.canai.board.investigation.RequirementsInterview;
import org.tubalabs.canai.board.investigation.TicketCreation;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.memories.CategoryApplication;
import org.tubalabs.canai.board.memories.CategoryDecisionDbo;
import org.tubalabs.canai.board.memories.EntryDecision;
import org.tubalabs.canai.board.memories.InvestigationKnowledge;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest.ResponseText;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.ToolApproval;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.git.GitCheckoutException;

@Slf4j
@RequiredArgsConstructor
public final class InvestigationRoom {
  private final BoardBaseDbo board;
  private final UUID id;
  private final InvestigationStores stores;
  private final InvestigationStore store;
  private final InvestigationRunner runner;
  private final YoloInvestigation yolo;
  private final BoardTicketManager tickets;
  private final InvestigationLogs logs;
  private final RestartAdmission admission;
  private final Optional<AgentClient> agent;
  private final Runnable remove;
  private final Map<UUID, CreationWorker> creations = new HashMap<>();
  private final TemporaryDownloads downloads = new TemporaryDownloads();
  private Thread worker;
  private boolean stopping;
  private long change;
  private long snapshot;
  private HarnessProgress progress = new HarnessProgress(OptionalInt.empty(), "");
  private UUID attempt;
  private LiveDiscussion discussion;
  private String messageId;
  private AnswerPreview preview;
  private long previewRevision;

  public Optional<URI> providerLink(UUID key) {
    return downloads.find(key);
  }

  public synchronized boolean running() {
    return worker != null;
  }

  synchronized Optional<HarnessProgress> activeProgress() {
    return running() ? Optional.of(progress) : Optional.empty();
  }

  public synchronized InvestigationHistory history(String revision) throws IOException {
    if (running()) {
      throw new InvestigationConflict("Wait for the investigation to finish.");
    }
    return store.history(id, revision);
  }

  public synchronized Conversation read() throws IOException {
    final Conversation chat = store.read(id);
    if (!running() && !admission.detaching()
        && admission.status().phase() == RestartAdmission.Phase.NORMAL
        && chat.latest().filter(t -> t.attempt().status() == Status.RUNNING)
        .isPresent()) {
      // A browser can reconnect between admission opening and the handover listener running.
      final UUID current = chat.turns().getLast().attempt().id();
      if (agent.filter(client -> client.known(current)).isPresent()) {
        return chat;
      }
      final TurnDbo turn = chat.turns().getLast().message();
      store.exchanges().finish(turn, Status.FAILED, Optional.empty(), Optional.of(
          interruptedMessage(turn)));
      return store.read(id);
    }
    return chat;
  }

  private Conversation check(String revision) throws IOException {
    final Conversation chat = read();
    if (running() || !chat.revision().equals(revision)) {
      throw new InvestigationConflict("This investigation changed. Check the latest message.");
    }
    return chat;
  }

  public void send(String revision, Kind kind, String text, List<TicketAttachmentUpload> uploads,
      Optional<EngineChoice> initialEngine) throws IOException {
    send(revision, new InvestigationMessage(kind, text, uploads, initialEngine, Optional.empty()));
  }

  public void send(String revision, InvestigationMessage message) throws IOException {
    if (message.kind().yolo()) {
      throw new InvestigationConflict("YOLO requires an explicit authorized message.");
    }
    if (message.kind() == Kind.COMPACT) {
      throw new IllegalArgumentException("Use Compact context to compact the investigation.");
    }
    final Operation operation = message.kind() == Kind.CHAT
        ? Operation.INVESTIGATION : Operation.SUGGESTION;
    start(operation, revision, message);
  }

  public Delivery steer(String revision, UUID submission, String text,
      List<TicketAttachmentUpload> uploads) throws IOException {
    try (final Permit ignored = admission.interactive(Operation.INVESTIGATION, board)) {
      final CompletableFuture<Delivery> receipt;
      synchronized (this) {
        final Conversation chat = read();
        if (discussion == null || stopping || !chat.revision().equals(revision)
            || chat.header().archived() || chat.interview().isPresent()
            || !chat.latest().orElseThrow().attempt().id().equals(attempt)) {
          throw new InvestigationConflict("This attempt no longer accepts live input.");
        }
        discussion.requireAvailable();
        final InvestigationMessage message = new InvestigationMessage(Kind.CHAT,
            TemporaryDownloads.input(text, store.local()), uploads, Optional.empty(),
            Optional.empty());
        receipt = discussion.send(submission, store.stageInput(chat, submission, message));
      }
      return receipt.join();
    }
  }

  public synchronized void decideTool(UUID request, boolean allow) {
    if (stopping || discussion == null || !discussion.decide(request, allow)) {
      throw new InvestigationConflict("This tool request is no longer pending.");
    }
  }

  void liveChanged() {
    publish(progress);
  }

  public void compact(String revision) throws IOException {
    start(Operation.INVESTIGATION, revision, new InvestigationMessage(Kind.COMPACT, "",
        List.of(), Optional.empty(), Optional.empty()));
  }

  public synchronized void answer(String revision, List<String> answers, List<String> comments,
      List<String> skipped, List<TicketAttachmentUpload> uploads, Optional<List<String>> categories)
      throws IOException {
    final RequirementsInterview interview = check(revision).interview()
        .orElseThrow(() -> new InvestigationConflict("This interview has ended."));
    send(revision, interview.reply(answers, comments, skipped, uploads, categories));
  }

  public synchronized void endInterview(String revision) throws IOException {
    final Conversation chat = check(revision);
    store.requireIdle(chat);
    final RequirementsInterview interview = chat.interview()
        .filter(item -> !chat.header().archived())
        .orElseThrow(() -> new InvestigationConflict("No active interview."));
    save(chat.header().toBuilder().endedInterview(Optional.of(interview.round())).build());
  }

  public synchronized void draft(String revision) throws IOException {
    final RequirementsInterview interview = check(revision).interview()
        .orElseThrow(() -> new InvestigationConflict("This interview has ended."));
    send(revision, interview.draft());
  }

  public void retry(String revision) throws IOException {
    start(Operation.RETRY, revision, new InvestigationMessage(Kind.CHAT, "",
        List.of(), Optional.empty(), Optional.empty()));
  }

  public synchronized void administer(String revision, boolean planning, boolean leaveWorkOpen,
      String text, List<TicketAttachmentUpload> uploads, Optional<EngineChoice> initialEngine)
      throws IOException {
    requireYolo();
    yolo.check(board, planning);
    final Optional<EngineChoice> choice;
    if ("new".equals(revision)) {
      choice = Optional.of(yolo.engine(board, initialEngine));
    } else {
      final Conversation chat = check(revision);
      if (!chat.header().yolo()) {
        throw new InvestigationConflict("The investigation mode cannot change.");
      }
      if (chat.plan().isPresent()) {
        throw new InvestigationConflict("Review or reject the current plan first.");
      }
      yolo.engine(board, chat.turns().getFirst().message().initialEngine());
      choice = initialEngine;
    }
    start(Operation.INVESTIGATION, revision, new InvestigationMessage(
        planning ? Kind.PLAN : Kind.EXECUTE, text, uploads, choice, Optional.empty()),
        Optional.empty(), !planning && leaveWorkOpen);
  }

  public enum Decision {
    APPROVE, REQUEST_CHANGES, REJECT
  }

  public synchronized void review(String revision, String digest, Decision decision,
      String feedback, boolean leaveWorkOpen) throws IOException {
    requireYolo();
    final Conversation chat = check(revision);
    final String plan = chat.plan().orElseThrow(() ->
        new InvestigationConflict("No plan awaiting approval.")).answer();
    if (chat.header().archived() || !MaintenanceApproval.digest(plan).equals(digest)) {
      throw new InvestigationConflict("Reopen and review the current plan.");
    }
    if (decision == Decision.REJECT) {
      final TurnDbo rejected = store.begin(chat, Kind.REJECT, "Plan rejected.", List.of(),
          Optional.empty());
      store.exchanges().finish(rejected, Status.COMPLETED, Optional.empty(), Optional.empty());
      publish("");
      return;
    }
    yolo.check(board, true);
    yolo.engine(board, chat.turns().getFirst().message().initialEngine());
    final boolean approve = decision == Decision.APPROVE;
    if (approve && !feedback.isBlank() || !approve && feedback.isBlank()) {
      throw new IllegalArgumentException("Use Request changes with feedback to revise the plan.");
    }
    start(Operation.INVESTIGATION, revision, new InvestigationMessage(
        approve ? Kind.EXECUTE : Kind.PLAN,
        approve ? "Approved this plan for one attempt." : feedback, List.of(),
        Optional.empty(), Optional.empty()), approve ? Optional.of(plan) : Optional.empty(),
        approve && leaveWorkOpen);
  }

  private void requireYolo() {
    if (!store.local()) {
      throw new InvestigationConflict("The investigation mode cannot change.");
    }
  }

  private void start(Operation operation, String revision, InvestigationMessage message)
      throws IOException {
    start(operation, revision, message, Optional.empty(), false);
  }

  private synchronized void start(Operation operation, String revision,
      InvestigationMessage message, Optional<String> approved, boolean leaveWorkOpen)
      throws IOException {
    final String text = message.text();
    if (message.kind().yolo() && !store.local()) {
      throw new InvestigationConflict("This action is unavailable in YOLO investigations.");
    }
    final String safe = TemporaryDownloads.input(text, store.local());
    final InvestigationMessage input = text.equals(safe) ? message
        : message.toBuilder().text(safe).build();
    final Permit permit = admission.interactive(operation, board);
    try {
      final PreparationTimer timer = new PreparationTimer();
      final Conversation current;
      try (final Span ignored = timer.measure(Phase.MESSAGE)) {
        current = prepare(revision, input, operation == Operation.RETRY);
      }
      final Optional<YoloInvestigation.Attempt> authorization = message.kind().yolo()
          ? Optional.of(new YoloInvestigation.Attempt(attempt, approved, leaveWorkOpen))
          : Optional.empty();
      worker = Thread.ofVirtual().start(() -> {
        try (permit) {
          execute(current, timer, authorization, Optional.empty(), permit);
        }
      });
    } catch (final IOException | RuntimeException | Error e) {
      permit.close();
      throw e;
    }
  }

  synchronized void resume(InvestigationResume saved) throws IOException {
    final Conversation current = store.read(id);
    final Conversation.Turn latest = current.latest().orElseThrow();
    if (running() || current.header().yolo() || latest.message().kind().yolo()
        || !latest.attempt().id().equals(saved.attempt())
        || latest.attempt().status() != Status.RUNNING) {
      return;
    }
    final Permit permit = admission.interactive(Operation.INVESTIGATION, board);
    try {
      attempt = latest.attempt().id();
      if (latest.message().kind() == Kind.CHAT && latest.message().interview().isEmpty()) {
        discussion = new LiveDiscussion(this, store.live(), current);
      }
      preview = new AnswerPreview();
      publish("Reconnecting to the running investigation…");
      worker = Thread.ofVirtual().start(() -> {
        try (permit) {
          execute(current, new PreparationTimer(), Optional.empty(), Optional.of(saved), permit);
        }
      });
    } catch (final RuntimeException | Error failure) {
      permit.close();
      throw failure;
    }
  }

  private Conversation prepare(String revision, InvestigationMessage message, boolean retry)
      throws IOException {
    final Kind kind = message.kind();
    if (!retry && (kind == Kind.CHAT || kind.yolo()) && "new".equals(revision)) {
      final InvestigationDbo draft = InvestigationDbo.draft(id).toBuilder()
          .yolo(kind.yolo()).sourceTicket(message.ticket().map(InvestigationTicket::id))
          .sourceCategory(message.sourceCategory())
          .sourceDream(message.dream().map(DreamSnapshot::label))
          .privateTicket(message.ticket().filter(InvestigationTicket::privateTicket).isPresent())
          .build();
      stores.start(titled(draft, message.text()), message);
    } else {
      continueChat(revision, message, retry);
    }
    final Conversation current = store.read(id);
    final Conversation.Turn latest = current.turns().getLast();
    attempt = latest.attempt().id();
    if (latest.message().kind() == Kind.CHAT && latest.message().interview().isEmpty()
        && !current.header().yolo()) {
      discussion = new LiveDiscussion(this, store.live(), current);
    }
    preview = new AnswerPreview();
    publish(switch (kind) {
      case PLAN -> "Preparing a read-only plan…";
      case EXECUTE -> "Starting one authorized attempt…";
      case COMPACT -> "Preparing to compact context…";
      default -> "Updating testing branch…";
    });
    return current;
  }

  private void continueChat(String revision, InvestigationMessage message, boolean retry)
      throws IOException {
    final Conversation chat = check(revision);
    if (chat.header().archived()) {
      throw new InvestigationConflict("Reopen this investigation to continue.");
    }
    if ((message.order().isPresent() || message.kind().drafting())
        && chat.lastAnswer().isPresent()) {
      runner.requireCreationEngine(board, chat);
    }
    if (message.kind() == Kind.COMPACT && !runner.canCompact(chat)) {
      throw new InvestigationConflict("Context compaction is unavailable for this investigation.");
    }
    if (retry) {
      store.retry(chat);
    } else {
      store.begin(chat, message);
    }
    if (chat.turns().isEmpty()) {
      final InvestigationDbo titled = titled(chat.header(), message.text());
      if (!titled.equals(chat.header())) {
        store.save(titled);
      }
    }
  }

  private static InvestigationDbo titled(InvestigationDbo item, String text) {
    if (!item.title().equals("New investigation") || text.isBlank()) {
      return item;
    }
    final String line = text.strip().lines().findFirst().orElseThrow()
        .replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", " ").strip();
    if (line.isBlank()) {
      return item;
    }
    final int length = Math.min(80, line.codePointCount(0, line.length()));
    return item.toBuilder().title(line.substring(0, line.offsetByCodePoints(0, length))).build();
  }

  private void execute(Conversation current, PreparationTimer timer,
      Optional<YoloInvestigation.Attempt> authorization, Optional<InvestigationResume> resume,
      Permit permit) {
    final Conversation.Turn latest = current.turns().getLast();
    final UUID exchange = latest.attempt().id();
    final ResponseText listener = discussion != null ? discussion : (key, delta) -> {
      if (latest.message().interview().isEmpty()) {
        append(exchange, key, delta);
      }
    };
    final InvestigationRunner.Updates updates = new InvestigationRunner.Updates(
        report -> progress(exchange, report), listener, () -> discard(exchange), timer, resume,
        permit::allowHandover, downloads);
    Optional<UUID> thread = Optional.empty();
    boolean detached = false;
    String error = "Operation interrupted.";
    try {
      if (authorization.isPresent()) {
        yolo.run(board, store, current, authorization.get(), updates);
      } else {
        thread = Optional.of(runner.run(board, store, current, updates));
      }
      error = "";
    } catch (final RunDetached held) {
      detached = admission.detachingCalls();
    } catch (final IOException | RuntimeException e) {
      if (!store.local() && !Thread.currentThread().isInterrupted()) {
        log.warn("Investigation {} attempt failed ({})", id, e.getClass().getSimpleName());
      }
      error = latest.message().kind().yolo() ? interruption(latest.message())
          : latest.message().kind() == Kind.COMPACT
          ? "Context compaction failed. Check the Design engine and run log."
          : e instanceof GitCheckoutException
          ? "Could not update testing. Check remote access, branch and local changes."
          : e instanceof InvestigationConflict || e instanceof AgentUpgradeRequired ? e.getMessage()
          : e instanceof InvalidPromptReplyException && latest.message().kind() == Kind.SEQUENTIAL
          ? "Expected one sequential ticket. Retry or clarify the shared task and item order."
          : e instanceof InvalidPromptReplyException && latest.message().kind().drafting()
          ? "Invalid ticket reply. Check distinct full prerequisite IDs and earlier proposal"
              + " numbers, then retry or clarify the request."
          : e instanceof InvalidPromptReplyException
              ? "The investigation engine returned an invalid reply."
              : "Could not complete this message. Check investigation settings and the run log.";
    } finally {
      if (detached) {
        release();
      } else {
        finish(latest.message(), thread, error);
      }
    }
  }

  private String interruptedMessage(TurnDbo turn) {
    if (turn.kind().yolo()) {
      return interruption(turn);
    }
    return turn.kind() == Kind.COMPACT ? "Context compaction interrupted. Completion unconfirmed."
        : "Interrupted. Retry this message.";
  }

  private static String interruption(TurnDbo turn) {
    return turn.kind() == Kind.EXECUTE
        ? "Execution unconfirmed. Changes may already have taken effect. Check the server before "
            + "authorizing a new attempt. Nothing will be retried automatically."
        : "Read-only review interrupted. No execution authorized. Send a new request to continue.";
  }

  private synchronized void finish(TurnDbo turn, Optional<UUID> thread, String error) {
    Thread.interrupted();
    final Status status = stopping ? Status.STOPPED
        : error.isEmpty() ? Status.COMPLETED : Status.FAILED;
    try {
      final String stopped = turn.kind().yolo() ? interruption(turn) : turn.kind() == Kind.COMPACT
          ? "Context compaction stopped. Completion unconfirmed." : "Stopped.";
      store.exchanges().finish(turn, status, thread, stopping ? Optional.of(stopped)
          : Optional.of(error).filter(message -> !message.isBlank()));
    } catch (final IOException e) {
      log.error("Could not save investigation response {}", id, e);
      return;
    } finally {
      release();
    }
    if (status == Status.COMPLETED && turn.interview().isPresent()) {
      suggestIfClear();
    }
  }

  private synchronized void release() {
    discard(attempt);
    discussion = null;
    worker = null;
    stopping = false;
    attempt = null;
    publish("");
  }

  private void suggestIfClear() {
    try {
      final Conversation chat = store.read(id);
      final RequirementsInterview interview = chat.interview().orElseThrow();
      if (interview.ready()) {
        send(chat.revision(), interview.draft());
      }
    } catch (final IOException | RuntimeException failure) {
      // Admission can close during restart. The saved assessment still allows resuming.
      log.warn("Could not start suggestions for investigation {}", id, failure);
    }
  }

  public synchronized void stop(String revision) throws IOException {
    if (running() && read().revision().equals(revision)) {
      shutdown();
      update(new HarnessProgress(OptionalInt.empty(), "Stopping…"));
    }
  }

  synchronized void shutdown() {
    if (running()) {
      stopping = true;
      discard(attempt);
      worker.interrupt();
    }
  }

  public synchronized void change(String revision, String title, boolean archived)
      throws IOException {
    final Conversation chat = check(revision);
    store.requireIdle(chat);
    save(chat.header().toBuilder().title(title.strip()).archived(archived).build());
  }

  public synchronized void apply(CategoryDecisionDbo choice, CategoryApplication catalog)
      throws IOException {
    final Conversation chat = read();
    store.requireIdle(chat);
    store.apply(chat, choice, catalog);
    save(chat.header());
  }

  public synchronized void decide(EntryDecision decision, InvestigationKnowledge catalog)
      throws IOException {
    final Conversation chat = read();
    store.requireIdle(chat);
    if (chat.header().privateChat() || chat.header().archived()
        || chat.turns().stream().noneMatch(turn -> turn.knowledgeProposals()
            && decision.chatExchange().filter(turn.attempt().id()::equals).isPresent())) {
      throw new InvestigationConflict("Review changes in an open board investigation.");
    }
    catalog.reviews().decide(decision, tickets.forBoard(board));
    save(chat.header());
  }

  public synchronized void decide(KnowledgeDecisionDbo decision, InvestigationKnowledge catalog)
      throws IOException {
    // The immutable exchange identifies the reviewed request even as later turns arrive.
    final Conversation chat = read();
    store.requireIdle(chat);
    store.decide(chat, decision, catalog);
    save(chat.header());
  }

  public synchronized void archive(String revision) throws IOException {
    final Conversation chat = check(revision);
    store.requireIdle(chat);
    final InvestigationDbo item = chat.header();
    if (!item.archived()) {
      save(item.toBuilder().archived(true).build());
    }
  }

  private void save(InvestigationDbo item) throws IOException {
    // Header-only edits must invalidate a selection even within the same clock tick.
    final Instant now = Instant.now();
    final Instant modified = now.isAfter(item.modified()) ? now : item.modified().plusNanos(1);
    store.save(item.toBuilder().modified(modified).build());
    publish(progress);
  }

  public enum Command {
    APPROVE, REJECT, REQUEST_CHANGES, PAUSE, RESUME, STOP
  }

  private CreationWorker creation(UUID turn) throws IOException {
    if (!creations.containsKey(turn)) {
      creations.put(turn, new CreationWorker(board, store, store.creation(read(), turn),
          tickets, runner, admission));
    }
    return creations.get(turn);
  }

  public synchronized CreationStateDbo progress(UUID turn) throws IOException {
    return creation(turn).progress();
  }

  public synchronized TicketCreation.History history(UUID turn) throws IOException {
    return creation(turn).history();
  }

  public synchronized void control(UUID turn, UUID revision, Command command, String user,
      String feedback) throws IOException {
    final Conversation current = read();
    if (current.header().archived() && command != Command.STOP && command != Command.PAUSE) {
      throw new InvestigationConflict("Reopen this investigation first.");
    }
    final boolean revise = command == Command.REQUEST_CHANGES;
    if (revise && (running() || current.interview().isPresent())) {
      throw new InvestigationConflict("Finish the current discussion first.");
    }
    creation(turn).control(revision, command, user, feedback);
    if (revise) {
      final Conversation.Turn original = current.turns().stream()
          .filter(item -> item.message().id().equals(turn)).findFirst().orElseThrow();
      final String text = "Revise the proposed plan for fresh approval. Previous request:\n"
          + original.text() + "\nPrevious plan:\n" + original.answer()
          + original.backlogPlan().map(plan -> "\nScope:\n" + AgentJson.encode(plan.scope()))
              .orElse("")
          + "\nRequested changes:\n" + feedback;
      send(current.revision(), new InvestigationMessage(original.message().kind(), text,
          List.of(), Optional.empty(), Optional.empty(), Optional.empty(),
          original.message().kind() == Kind.CHAT ? Optional.empty() : original.message().order()));
    }
  }

  public synchronized void trash(String revision) throws IOException {
    final Conversation chat = check(revision);
    store.requireIdle(chat);
    for (final Conversation.Turn turn : chat.turns()) {
      if (turn.message().automatic() && turn.attempt().status() == Status.COMPLETED) {
        final CreationWorker job = creation(turn.message().id());
        final CreationStateDbo state = job.progress();
        if (job.running() || !state.finished() && state.status() != CreationStateDbo.Status.PLAN) {
          throw new InvestigationConflict("Stop ticket creation before deleting this investigation.");
        }
      }
    }
    logs.delete(board, id);
    store.delete(id);
    remove.run();
    publish("");
  }

  public synchronized void rejectSuggestion(String revision, UUID turn, int number)
      throws IOException {
    store.rejectSuggestion(check(revision), turn, number);
    publish("");
  }

  public synchronized void undoRejection(String revision, UUID turn, int number)
      throws IOException {
    store.undoRejection(check(revision), turn, number);
    publish("");
  }

  public synchronized List<TicketId> promote(String revision, UUID turn,
      List<? extends Review> selected, String user) throws IOException {
    final Conversation chat = read();
    if (store.local()) {
      throw new InvestigationConflict("YOLO investigations cannot create tickets.");
    }
    final boolean replay = selected != null && selected.size() == 1 && selected.getFirst() != null
        && chat.alreadyPublished(revision, turn, selected.getFirst().number());
    if (running() || !chat.revision().equals(revision) && !replay) {
      throw new InvestigationConflict("This investigation changed. Check the latest message.");
    }
    try {
      return new InvestigationPromotion(store, tickets.forBoard(board))
          .create(chat, turn, selected, user);
    } finally {
      if (!chat.revision().equals(store.read(id).revision())) {
        publish("");
      }
    }
  }

  public synchronized InputStream open(InvestigationFileDbo file) throws IOException {
    return store.open(id, file);
  }

  private synchronized void progress(UUID exchange, HarnessProgress report) {
    if (exchange.equals(attempt) && preview != null
        && (discussion == null || discussion.progress(report))) {
      update(report);
    }
  }

  synchronized void append(UUID exchange, String key, String delta) {
    if (!exchange.equals(attempt) || preview == null) {
      return;
    }
    final boolean replaced = messageId != null && !key.equals(messageId);
    if (replaced) {
      preview = new AnswerPreview();
    }
    messageId = key;
    if (preview.append(delta) || replaced) {
      previewRevision++;
      update(progress);
    }
  }

  private synchronized void discard(UUID exchange) {
    if (exchange.equals(attempt) && preview != null) {
      if (discussion != null) {
        discussion.close();
      }
      messageId = null;
      preview = null;
      previewRevision++;
      update(progress);
    }
  }

  private void publish(String text) {
    publish(new HarnessProgress(OptionalInt.empty(), text));
  }

  private void publish(HarnessProgress report) {
    snapshot++;
    update(report);
  }

  private void update(HarnessProgress report) {
    progress = report;
    change++;
    notifyAll();
  }

  public synchronized Signal await(long seen, long previousSnapshot)
      throws InterruptedException, IOException {
    if (seen == change) {
      wait(15000);
    }
    // The streaming thread outlives its servlet request. read() can repair interrupted turns.
    try (final Permit permit = admission.read().orElseThrow()) {
      final Optional<Conversation> chat = previousSnapshot == snapshot ? Optional.empty()
          : Optional.of(read());
      return new Signal(change, snapshot, progress, chat,
          discussion == null ? List.of() : discussion.approvals(),
          new Preview(Optional.ofNullable(attempt),
              previewRevision, preview == null ? "" : TemporaryDownloads.preview(preview.answer())));
    }
  }

  public record Signal(long version, long snapshot, HarnessProgress progress,
                       Optional<Conversation> chat, List<ToolApproval> approvals, Preview preview) {
  }

  public record Preview(Optional<UUID> attempt, long revision, String answer) {
  }
}

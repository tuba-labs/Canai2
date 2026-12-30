package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.context.RepositoryContexts;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.edit.DraftEditing;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TicketCreation;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.EntryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.board.prompts.InvestigationPrompt;
import org.tubalabs.canai.board.prompts.context.CreationContext;
import org.tubalabs.canai.board.prompts.context.InvestigationContext;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.export.AttemptExports;
import org.tubalabs.canai.integration.ai.export.ExportStorage;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Mode;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Component
@Slf4j
@RequiredArgsConstructor
public class InvestigationRunner {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final GitInvestigation git;
  private final HarnessRegistry harnesses;
  private final InvestigationLogs logs;
  private final HarnessRunManager runs;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final DraftEditing editing;
  private final ExportStorage exports;
  private final RepositoryContexts contexts;

  record Updates(Consumer<HarnessProgress> progress, HarnessRequest.ResponseText responseText,
                 Runnable discard, PreparationTimer timer, Optional<InvestigationResume> resume,
                 Runnable handoverReady, TemporaryDownloads downloads) {
  }

  public boolean canCompact(Conversation chat) {
    return !chat.header().privateChat() && !chat.header().archived()
        && chat.latest().filter(turn -> turn.attempt().status() == Status.RUNNING).isEmpty()
        // Compaction would replace the failed interview turn as the retry target.
        && chat.interview().filter(item -> !item.ready() && item.questions().isEmpty()).isEmpty()
        && chat.turns().stream().noneMatch(turn -> !turn.pending().isEmpty())
        && chat.lastDiscussion().filter(answer -> answer.thread().isPresent())
            .flatMap(ExchangeDbo::engine).flatMap(choice -> harnesses.find(choice.harness()))
            .filter(Harness::enabled).filter(Harness::supportsCompaction).isPresent();
  }

  UUID run(BoardBaseDbo board, InvestigationStore store, Conversation chat,
      Updates updates) throws IOException {
    final Conversation.Turn latest = chat.turns().getLast();
    final TurnDbo turn = latest.message();
    final PreparationTimer timer = updates.timer();
    timer.scheduled();
    timer.mode(turn.sequence() == 1 ? Mode.NEW_CHAT : Mode.FOLLOW_UP);
    final AtomicReference<HarnessRun> launched = new AtomicReference<>();
    try (final AttemptExports outputs = exports.open(latest.attempt().id())) {
      return execute(board, store, chat, updates, launched::set, outputs);
    } finally {
      final Optional<Instant> first = Optional.ofNullable(launched.get())
          .flatMap(HarnessRun::firstModelRequest);
      final String operation = turn.kind() == Kind.CHAT ? "INVESTIGATION" : turn.kind().name();
      final boolean interrupted = Thread.interrupted();
      try {
        if (updates.resume().isEmpty()) {
          store.exchanges().measured(turn, latest.attempt().id(), timer.snapshot(operation, first));
        }
      } catch (final IOException failure) {
        log.warn("Could not save preparation for {}", latest.attempt().id(), failure);
      } finally {
        if (interrupted) {
          Thread.currentThread().interrupt();
        }
      }
    }
  }

  private UUID execute(BoardBaseDbo board, InvestigationStore store, Conversation chat,
      Updates updates, Consumer<HarnessRun> started, AttemptExports outputs) throws IOException {
    final Conversation.Turn latest = chat.turns().getLast();
    final TurnDbo turn = latest.message();
    if (chat.header().yolo() || turn.kind().yolo()) {
      throw new InvestigationConflict("YOLO requires a separate authorization.");
    }
    final boolean fork = turn.kind().drafting();
    final boolean interview = turn.interview().isPresent();
    final Optional<InvestigationResume> resume = updates.resume();
    final Set<UUID> references = resume.isPresent() ? resume.get().references()
        : store.referencedInvestigations(chat.header().id());
    final EngineChoice choice = resume.isPresent() ? resume.get().choice()
        : selectedEngine(board, chat, interview);
    final Optional<ExchangeDbo> previous = chat.lastAnswerFor(choice);
    final Optional<HarnessThread> thread = resume.isPresent() ? resume.get().thread()
        : previous.flatMap(ExchangeDbo::thread).map(id -> new HarnessThread(id, fork));
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("Investigation engine unavailable."));
    final Consumer<HarnessRun> observing = harness.supportsHandover()
        ? started.andThen(run -> updates.handoverReady().run()) : started;
    final Path checkout = boards.sourceCheckoutDirectory(board);
    final Path directory = logs.directory(board, turn.investigationId())
        .resolve(latest.attempt().id().toString());
    if (turn.kind() == Kind.COMPACT) {
      final UUID session = thread.orElseThrow().id();
      final HarnessRequest request = HarnessRequest.compact(choice, checkout, directory,
          updates.progress(), session);
      final HarnessResult result = runs.converse(board, harness, managed(harness, board, store, chat,
          updates, request.toBuilder().timer(Optional.of(updates.timer())).build(),
          Optional.empty(), Optional.empty(), references), updates.discard(),
          observing, Optional.empty(), attempt(board, chat, choice, "INVESTIGATION_COMPACTION"));
      if (result.threadId().filter(session::equals).isEmpty()) {
        throw new AgentException("Compaction returned a different investigation session.");
      }
      store.exchanges().record(turn, result);
      return session;
    }
    final Prepared prepared;
    if (resume.isPresent()) {
      final InvestigationResume saved = resume.get();
      prepared = new Prepared(new RenderedPrompt(saved.type().orElseThrow(),
          store.exchanges().prompt(latest), saved.contract().orElseThrow().restore(),
          Map.of(), saved.revision()), latest.attempt().commit().orElseThrow());
    } else {
      prepared = prepare(board, store, chat, updates, checkout, choice, previous, thread,
          harness, references);
    }
    final RenderedPrompt rendered = prepared.prompt();
    final HarnessRequest ordinary = new HarnessRequest(choice, rendered.text(), checkout, directory,
        HarnessRequest.Access.READ_ONLY, updates.progress(),
        thread, fork ? Optional.empty() : Optional.of(updates.responseText()))
        .toBuilder().conversation(chat.header().id()).timer(Optional.of(updates.timer())).build();
    final HarnessRequest request = resume.isEmpty() && turn.sequence() == 1 && !interview
        && !fork && thread.isEmpty()
        ? ordinary.toBuilder().repositoryFork(contexts.fork(board, ordinary,
            Optional.of(prepared.commit()), rendered.type())).build() : ordinary;
    return discuss(board, store, chat, updates, observing, outputs, references, request, harness,
        rendered);
  }

  private EngineChoice selectedEngine(BoardBaseDbo board, Conversation chat, boolean interview)
      throws IOException {
    final EngineChoice discussion = engine(board, chat);
    return interview ? settings.loadTicketDefaults(board).suggestedInvestigationInterviewEngine()
        .orElse(discussion) : discussion;
  }

  private record Prepared(RenderedPrompt prompt, String commit) {
  }

  private Prepared prepare(BoardBaseDbo board, InvestigationStore store, Conversation chat,
      Updates updates, Path checkout, EngineChoice choice, Optional<ExchangeDbo> previous,
      Optional<HarnessThread> thread, Harness harness, Set<UUID> references) throws IOException {
    final TurnDbo turn = chat.latest().orElseThrow().message();
    final boolean fork = turn.kind().drafting();
    final boolean interview = turn.interview().isPresent();
    final String branch = settings.loadBranches(board).testingBranch()
        .orElseThrow(() -> new AgentException("Choose a testing branch."));
    final String commit = git.refresh(checkout, boards.remote(board), branch, updates.timer());
    final boolean yolo = (fork || interview) && settings.yolo(board).enabled();
    final BoardPromptService service = prompts.forBoard(board);
    final String guidance = fork || interview
        ? InvestigationContext.ticketInstructions(chat, yolo, service.fragments()) : "";
    final RenderedPrompt rendered;
    try (final Span ignored = updates.timer().measure(Phase.PROMPT)) {
      final Investigation input = new Investigation(branch, commit,
          previous.flatMap(ExchangeDbo::commit), store.references(chat, fork || interview),
          guidance + InvestigationContext.message(chat, previous, service.fragments()), yolo,
          turn.kind() == Kind.SEQUENTIAL);
      final Optional<String> revision = turn.sequence() == 1 && !memories.disabled(board)
          ? store.firstKnowledgeRevision(chat.header().id()) : Optional.empty();
      final List<String> included = turn.sequence() == 1
          ? store.contextCategories(turn) : List.of();
      final Optional<KnowledgeVersion> pinned = revision.isPresent()
          && !included.containsAll(chat.categories())
          ? Optional.of(memories.revision(board, revision.get())) : Optional.empty();
      final InvestigationPrompt prompt = InvestigationPrompt.render(service,
          input, chat, previous, harness.supportsBoardMcp(),
          included, pinned, splitTargets(board, chat));
      final RenderedPrompt linked = thread.isPresent() ? prompt.rendered()
          : prompt.withSource(service.fragments(), chat.header().sourceDream().isPresent()
              ? "Dreaming finding" : "ticket", store.sourceContext(chat.header()));
      rendered = turn.sequence() == 1
          ? new InvestigationPrompt(linked, prompt.guidance()).withSelection(
              service.fragments(), store.firstContext(chat.header().id()), !references.isEmpty(),
              revision, harness.supportsBoardMcp()) : linked;
      store.exchanges().prepare(turn, branch, commit, choice, rendered.text(), prompt.guidance());
    }
    updates.progress().accept(new HarnessProgress(OptionalInt.empty(),
        turn.automatic() ? "Planning tickets…" : fork ? "Drafting tickets…"
            : interview ? "Checking requirements…"
            : "Investigating " + branch + "…"));
    return new Prepared(rendered, commit);
  }

  private List<MemoryReview> splitTargets(BoardBaseDbo board, Conversation chat)
      throws IOException {
    if (chat.header().privateChat()) {
      return List.of();
    }
    final Set<UUID> exchanges = chat.turns().stream().filter(Conversation.Turn::knowledgeProposals)
        .map(turn -> turn.attempt().id()).collect(Collectors.toSet());
    final Optional<UUID> source = chat.sourceProposal();
    if (source.isEmpty() && exchanges.isEmpty() || memories.disabled(board)) {
      return List.of();
    }
    return memories.suggestionsForBoard(board).pending().stream().filter(MemoryReview::canSplit)
        .filter(review -> source.filter(review.suggestion().id()::equals).isPresent()
            || review.suggestion().proposal() instanceof EntryProposal entry
            && entry.chatExchange().filter(exchanges::contains).isPresent()).toList();
  }

  private HarnessRequest managed(Harness harness, BoardBaseDbo board, InvestigationStore store,
      Conversation chat,
      Updates updates, HarnessRequest request, Optional<RenderedPrompt> prompt,
      Optional<String> revision, Set<UUID> references) {
    if (!harness.supportsHandover()) {
      if (updates.resume().isPresent()) {
        throw new AgentException("Cannot collect this turn without its original service.");
      }
      return request;
    }
    return updates.resume().orElseGet(() -> InvestigationResume.capture(board, chat,
        store.local(), request, prompt, revision, references))
        .bind(request, updates.resume().isPresent());
  }

  private static Attempt attempt(BoardBaseDbo board, Conversation chat, EngineChoice choice,
      String work) {
    final ExchangeDbo exchange = chat.turns().getLast().attempt();
    return new Attempt(board.id(), exchange.id(), exchange.started().toEpochMilli(), choice,
        work, Optional.empty(), chat.categories());
  }

  private UUID discuss(BoardBaseDbo board, InvestigationStore store, Conversation chat,
      Updates updates, Consumer<HarnessRun> started, AttemptExports outputs, Set<UUID> references,
      HarnessRequest original, Harness harness, RenderedPrompt rendered) throws IOException {
    final Conversation.Turn latest = chat.latest().orElseThrow();
    final EngineChoice choice = original.choice();
    final Optional<HarnessThread> thread = original.thread();
    final TurnDbo turn = latest.message();
    final boolean fork = turn.kind().drafting();
    final boolean interview = turn.interview().isPresent();
    final Optional<KnowledgeVersion> knowledge = !interview
        && (harness.supportsBoardMcp() || fork || chat.discovering())
        ? knowledge(board, chat, rendered) : Optional.empty();
    final HarnessRequest request = managed(harness, board, store, chat, updates, original,
        Optional.of(rendered), knowledge.map(KnowledgeVersion::revision)
            .or(rendered::contextRevision), references);
    final HarnessResult result;
    if (!interview && (harness.supportsBoardMcp() || fork || chat.discovering())) {
      try (final ProposalSession session = new ProposalSession(board, chat, tickets, settings,
          memories, choice, store, references, outputs, knowledge)) {
        final Attempt attempt = attempt(board, chat, choice, rendered.type().name());
        final HarnessRequest proposal = session.permits(board, ProposalSession.Tool.LIST_MEDIA)
            ? request.toBuilder().media(Optional.of(new InvestigationMedia(outputs,
                Math.min(exports.fileBytes(), exports.runBytes())))).build() : request;
        result = harness.supportsBoardMcp()
            ? runs.propose(board, harness, proposal, updates.discard(), started,
                session.revision().or(rendered::contextRevision), attempt, session)
            : runs.converse(board, harness, request, updates.discard(), started,
                rendered.contextRevision(), attempt);
        session.close();
        final UUID id = record(store, latest, rendered, result, thread, fork, outputs,
            Optional.of(session), updates.downloads());
        outputs.close();
        if (!session.downloadsOnly()) {
          session.save(editing, result);
        }
        return id;
      }
    } else if (store.local()) {
      final HarnessRun run = runs.privateInvestigation(board, request,
          () -> harness.start(request));
      result = runs.awaitConversation(harness, run, updates.discard(), started);
    } else {
      result = runs.converse(board, harness, request, updates.discard(), started,
          rendered.contextRevision(), attempt(board, chat, choice, rendered.type().name()));
    }
    return record(store, latest, rendered, result, thread, fork, outputs, Optional.empty(),
        updates.downloads());
  }

  private Optional<KnowledgeVersion> knowledge(BoardBaseDbo board, Conversation chat,
      RenderedPrompt rendered) throws IOException {
    if (chat.header().privateChat() || chat.discovering()
        || chat.latest().orElseThrow().message().kind() != Kind.CHAT || memories.disabled(board)) {
      return Optional.empty();
    }
    return Optional.of(rendered.contextRevision().isPresent()
        ? memories.revision(board, rendered.contextRevision().get()) : memories.current(board));
  }

  private UUID record(InvestigationStore store, Conversation.Turn latest, RenderedPrompt rendered,
      HarnessResult result, Optional<HarnessThread> thread, boolean fork, AttemptExports outputs,
      Optional<ProposalSession> session, TemporaryDownloads downloads) throws IOException {
    final TurnDbo turn = latest.message();
    final PromptReply reply;
    try {
      reply = rendered.validateReply(result.response());
    } catch (final InvalidPromptReplyException invalid) {
      store.exchanges().recordUsage(turn, result);
      throw invalid;
    }
    final HarnessResult saved = reply instanceof PromptReply.Answer && turn.kind() == Kind.CHAT
        ? downloads.protect(result) : result;
    final PromptReply safe = saved == result ? reply : rendered.validateReply(saved.response());
    store.exchanges().record(turn, saved);
    final UUID id = result.threadId().orElseThrow(() -> new AgentException("Missing session."));
    if (thread.isPresent() && thread.get().id().equals(id) == fork) {
      throw new AgentException("Unexpected session returned by the investigation engine.");
    }
    if (session.isPresent()) {
      session.get().accept(safe);
    }
    if (safe instanceof PromptReply.Answer answer && !answer.files().isEmpty()) {
      store.answerFiles(latest, session.orElseThrow().files(answer.files()), outputs);
    }
    return id;
  }

  void generate(BoardBaseDbo board, InvestigationStore store, TicketCreation creation,
      CreationStateDbo state, CreationSession session) throws IOException {
    final Conversation context = creation.context();
    final ExchangeDbo plan = context.latest().orElseThrow().attempt();
    final EngineChoice choice = plan.engine().orElseThrow();
    if (session.reviewPending()) {
      // The generator may have stopped before returning a thread. Fork the approved plan
      // with the saved batch instead of requesting another batch or repeating its tools.
      session.editDrafts(editing, store, context, choice, plan.thread(),
          context.latest().orElseThrow().answer());
      return;
    }
    final Harness harness = harnesses.find(choice.harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("Investigation engine unavailable."));
    final BoardPromptService service = prompts.forBoard(board);
    final Investigation input = new Investigation(plan.branch().orElseThrow(),
        plan.commit().orElseThrow(), Optional.empty(), store.references(context, true),
        InvestigationContext.ticketInstructions(context, settings.yolo(board).enabled(),
            service.fragments())
            + InvestigationContext.transcript(context), false,
        context.latest().orElseThrow().message().kind() == Kind.SEQUENTIAL);
    final RenderedPrompt prompt = service.creationBatch(input,
        new CreationContext(state, creation.maximum(), creation.plan(), session.registered(),
            session.edits()));
    final UUID batch = UUID.randomUUID();
    final Path directory = logs.directory(board, context.header().id()).resolve(batch.toString());
    final HarnessRequest request = new HarnessRequest(choice, prompt.text(),
        boards.sourceCheckoutDirectory(board), directory, HarnessRequest.Access.READ_ONLY)
        .toBuilder().conversation(context.header().id()).build();
    session.prepareStructuredReply(settings.boardOverrides(board).editTicketDrafts());
    final Attempt attempt = Attempt.interactive(board.id(), batch, choice,
        "INVESTIGATION_TO_TICKETS", context.categories());
    final HarnessResult result = harness.supportsBoardMcp()
        ? runs.createTickets(board, harness, request, session, attempt)
        : runs.converse(board, harness, request, session::close, ignored -> {}, Optional.empty(),
            attempt);
    session.accept((PromptReply.Batch) prompt.validateReply(result.response()));
    session.editDrafts(editing, store, context, choice, result.threadId(), result.response());
  }

  void requireCreationEngine(BoardBaseDbo board, Conversation chat) throws IOException {
    final EngineChoice choice = engine(board, chat);
    if (harnesses.find(choice.harness()).filter(Harness::enabled).isEmpty()) {
      throw new IllegalArgumentException("Drafting needs an enabled investigation engine.");
    }
  }

  private EngineChoice engine(BoardBaseDbo board, Conversation chat) throws IOException {
    final Optional<EngineChoice> selected = chat.lastDiscussion().flatMap(ExchangeDbo::engine)
        .or(() -> chat.turns().getFirst().message().initialEngine());
    if (selected.isPresent()) {
      return selected.get();
    }
    return settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .orElseThrow(() -> new AgentException("Choose an investigation engine."));
  }
}

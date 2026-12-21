package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.execution.TicketMergePlan.Prepared;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Mode;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.github.GitHubAppException;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketIntegration {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitMerges git;
  private final TicketStepAttempts attempts;
  private final TicketStepHistory history;
  private final MergeVerification verification;
  private final TicketPublication publication;
  private final CanaiRuntimeDirectory runtime;
  private final DependencyGate dependencies;
  private final TicketProgress progress;

  void run(TicketExecution execution, Path board) throws IOException {
    run(execution, board, Optional.empty());
  }

  void run(TicketExecution execution, Path board, Optional<MicroMerge> micro) throws IOException {
    TicketExecution.checkInterrupted();
    final TicketDbo ticket = execution.owned(() -> {
      final TicketDbo current = execution.ticket();
      execution.store().timeLog().record(current, Phase.WORKING);
      return current;
    });
    final Key key = new Key(execution.board().id(), ticket.id());
    new MergeRetries(execution.store()).progress(ticket.metadata())
        .ifPresent(label -> progress.retrying(key, label));
    try {
      integrate(execution, board, ticket, micro);
    } finally {
      progress.endRetry(key);
    }
  }

  private void integrate(TicketExecution execution, Path board, TicketDbo ticket,
      Optional<MicroMerge> micro) throws IOException {
    if (execution.store().blocker(ticket.id())
        .filter(item -> item.kind() == TicketBlocker.Kind.AI_TESTS).isPresent()) {
      return;
    }
    final BoardSettingsDbo config = settings.loadTicketDefaults(execution.board());
    final boolean revert = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().REVERTING;
    final Path root = runtime.path().resolve("runs").resolve(execution.board().id())
        .resolve(ticket.id().value());
    final TicketMergePlan plan = new TicketMergePlan(execution, board, boards, git);
    final Optional<PublicationRetry> retry = execution.owned(() ->
        PublicationRetry.current(execution, ticket));
    final Prepared prepared;
    try {
      synchronized (execution.store().dependencies()) {
        final DependencyGate.Snapshot snapshot =
            dependencies.snapshot(execution.board(), execution.store())
                .measuring(execution.timer());
        if (!snapshot.check(ticket.metadata()).allowed()) {
          return;
        }
        retry.ifPresent(previous -> verification.requireReply(execution, previous));
        prepared = plan.prepare(config.branches(), ticket,
            snapshot.validatedTip().map(Source::commit), retry);
      }
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      if (retry.isPresent()) {
        final PublicationRetry previous = retry.orElseThrow();
        TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED
            .diagnostic(previous.attempt(), e, Optional.of(previous.head())));
      } else {
        reject(execution, ticket, config, revert, micro, root, e);
      }
      return;
    }
    final MergeRefs refs = prepared.refs();
    final Path workspace = plan.workspace(root, refs, revert);
    if (retry.isPresent() && retry.orElseThrow().matches(refs)) {
      final PublicationRetry previous = retry.orElseThrow();
      publication.complete(plan, workspace, refs, previous.head(), List.of(), previous.attempt(),
          prepared.published());
      return;
    }
    final List<String> reverts;
    try {
      if (micro.isPresent() && (!micro.orElseThrow().unchanged(plan, refs)
          || verification.forMerge(plan, refs).isEmpty())) {
        MicroMerge.queueAssessment(execution);
        return;
      }
      reverts = revert ? plan.reverts(ticket) : List.of();
      execution.timer().mode(Files.isDirectory(workspace) ? Mode.RESUMED : Mode.FRESH);
      try (final Span ignored = execution.timer().measure(Preparation.Phase.WORKSPACE)) {
        if (revert) {
          git.openRevert(board, workspace, refs, reverts);
        } else {
          git.open(board, workspace, refs);
          if (micro.isPresent() && git.hasConflicts(workspace)) {
            MicroMerge.queueAssessment(execution);
            return;
          }
        }
      }
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      reject(execution, ticket, config, revert, micro, root, e);
      return;
    }
    if (micro.isPresent()) {
      verifyAndPublish(plan, workspace, refs, reverts, List.of(), List.of(),
          micro.orElseThrow().diagnostics(Optional.of(refs)), prepared.published());
      return;
    }
    final PromptWork context = PromptWork.builder().sourceRef(Optional.of(refs.source()))
        .targetRef(Optional.of(refs.target())).mergedCommits(reverts)
        .implementationVerification(revert || refs.tag().isPresent()
            ? Optional.empty() : verification.forMerge(plan, refs)).build();
    final Optional<Result> result = attempts.obtain(execution, ticket,
        invocation(execution, ticket, config, revert, context, workspace));
    if (result.isPresent()) {
      apply(plan, workspace, refs, reverts, result.orElseThrow());
    }
  }

  private Invocation invocation(TicketExecution execution, TicketDbo ticket,
      BoardSettingsDbo config, boolean revert, PromptWork work, Path directory) {
    final boolean reviewed = !revert && ticket.aiTests()
        && execution.store().aiTests().revision(ticket.id())
        .filter(revision -> execution.store().aiTests().confirmed(ticket.id(), revision))
        .isPresent();
    final EngineChoice engine = reviewed ? ticket.suggestedImplementationEngine()
        : config.suggestedMergeEngine().orElse(ticket.suggestedImplementationEngine());
    final boolean resume = TicketStepHistory.hasAttempts(execution, ticket);
    final PromptType type = revert ? (resume ? PromptType.REVERT_RESUME : PromptType.REVERT)
        : resume ? PromptType.MERGE_RESUME : PromptType.MERGE;
    return new Invocation(type, work.toBuilder().progress(history.progress(execution, ticket))
        .build(), engine, directory);
  }

  private void reject(TicketExecution execution, TicketDbo ticket, BoardSettingsDbo config,
      boolean revert, Optional<MicroMerge> micro, Path root, RuntimeException e) throws IOException {
    log.warn("Cannot prepare integration for {}", ticket.id());
    final Optional<TicketMergeDbo> checkpoint = execution.store().merges()
        .find(ticket.id(), TicketMergeDbo.key(ticket.id()));
    if (micro.isPresent()) {
      TicketStepOutcome.fail(execution, RepositoryStep.MERGE_PREPARATION_FAILED.diagnostic(
          micro.orElseThrow().diagnostics(checkpoint.flatMap(TicketMergeDbo::inputs)),
          e, Optional.empty()));
      return;
    }
    final PromptWork inputs = PromptWork.builder()
        .sourceRef(checkpoint.map(TicketMergeDbo::source))
        .targetRef(checkpoint.flatMap(TicketMergeDbo::inputs).map(MergeRefs::target)).build();
    final Invocation rejected = invocation(execution, ticket, config, revert, inputs, root);
    attempts.reject(execution, ticket, rejected, RepositoryStep.MERGE_PREPARATION_FAILED, e);
  }

  private void apply(TicketMergePlan plan, Path workspace, MergeRefs refs, List<String> reverts,
      Result result) throws IOException {
    final TicketExecution execution = plan.execution();
    if (result.reply() instanceof PromptReply.Questions
        || result.reply() instanceof PromptReply.Failure) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    if (!(result.reply() instanceof PromptReply.GitChange change)) {
      throw new IllegalStateException("Missing Git change evidence.");
    }
    verifyAndPublish(plan, workspace, refs, reverts, change.commits(),
        change.invalidatedGoals(), result.diagnostics(), false);
  }

  private void verifyAndPublish(TicketMergePlan plan, Path workspace, MergeRefs refs,
      List<String> reverts, List<String> commits, List<UUID> invalidated,
      AttemptDiagnostics diagnostics,
      boolean confirmOnly) throws IOException {
    final TicketExecution execution = plan.execution();
    final String head;
    try {
      head = plan.verify(workspace, refs, commits, reverts);
    } catch (final GitCheckoutException | GitHubAppException e) {
      TicketExecution.checkInterrupted();
      log.warn("Could not verify change for {}", execution.id());
      TicketStepOutcome.fail(execution, RepositoryStep.VERIFICATION_FAILED
          .diagnostic(diagnostics, e, Optional.empty()));
      return;
    }
    try {
      if (!invalidated.isEmpty()) {
        execution.owned(() -> {
          execution.store().aiTests().invalidate(execution.ticket().metadata(), invalidated, head);
          return null;
        });
      }
      publication.complete(plan, workspace, refs, head, reverts, diagnostics, confirmOnly);
    } catch (final TicketMergePlan.MicroTargetChanged e) {
      TicketExecution.checkInterrupted();
      MicroMerge.queueAssessment(execution);
    }
  }
}

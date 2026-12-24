package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.cleanup.WorkspacePools;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Mode;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.MergeRefs;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketWorkspace {
  private final CanaiRuntimeDirectory runtime;
  private final GitTicketWorkspace git;
  private final TicketStepAttempts attempts;
  private final TicketStageHooks hooks;
  private final WorkspacePools pools;
  private final SubtaskMedia media;

  static Path directory(CanaiRuntimeDirectory runtime, BoardBaseDbo board, TicketId id) {
    return runtime.path().resolve("runs").resolve(board.id()).resolve(id.value())
        .resolve("workspace");
  }

  boolean checkpoint(TicketExecution execution, Path board, Checkout checkout, Result result,
      PromptReply.Sequential batch) {
    return execution.owned(() -> new SubtaskCheckpoints(execution, board, checkout.directory(),
        result.diagnostics(), git, false, media).finish(batch, result.request().usesTestingTools()));
  }

  Optional<Result> implement(TicketExecution execution, TicketDbo ticket, Path board,
      Checkout checkout, long entry, PromptType type, PromptWork context) throws IOException {
    final Invocation invocation = new Invocation(type, context,
        ticket.suggestedImplementationEngine(), checkout.directory(), () -> {
          final Checkout prepared = preparedCheckout(execution, checkout, type);
          hooks.run(execution, TicketHook.BEGIN_IMPLEMENTATION, entry, checkout.directory(),
              context);
          TicketExecution.checkInterrupted();
          try (final Span ignored = execution.timer().measure(Phase.CHECKOUT)) {
            git.verifyImplementation(board, prepared);
          }
          TicketExecution.checkInterrupted();
        });
    return attempts.obtain(execution, ticket, invocation);
  }

  private Checkout preparedCheckout(TicketExecution execution, Checkout checkout, PromptType type) {
    if (type == PromptType.IMPLEMENTATION || checkout.reworkTarget().isPresent()) {
      return checkout;
    }
    // An interrupted refresh_testing can leave a pinned merge without a failed merge exchange.
    try (final Span ignored = execution.timer().measure(Phase.CHECKOUT)) {
      return checkout.toBuilder().reworkTarget(git.pending(checkout.directory())).build();
    }
  }

  Optional<Checkout> open(TicketExecution execution, Path board, TicketDbo ticket, Source source,
      boolean starting) throws IOException {
    final Path directory = directory(runtime, execution.board(), ticket.id());
    final String branch = TicketBranchName.forTicket(ticket.metadata());
    final boolean design = ticket.ticketSubState().orElseThrow()
        == TicketStatus.RUNNING.substate().DESIGNING;
    try {
      if (source.branches().testingBranch().filter(branch::equals).isPresent()) {
        throw GitFailure.BRANCH_COLLISION.failure();
      }
      final Checkout checkout;
      execution.timer().mode(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
          ? Mode.RESUMED : Mode.FRESH);
      try (final Span ignored = execution.timer().measure(Phase.WORKSPACE)) {
        checkout = git.open(board, directory, branch, source.commit(), starting,
            starting ? Optional.of(pools.forBoard(execution.board(), board)) : Optional.empty());
      }
      if (!design) {
        git.configureOrigin(directory, execution.board().gitPath(),
            Optional.ofNullable(execution.board().sshKey()).map(Path::of),
            TicketMergePlan.testingBranch(source.branches(), ticket));
      }
      if (design && !checkout.head().equals(checkout.base())) {
        throw GitFailure.DESIGN_HEAD_CHANGED.mismatch(checkout.base(), checkout.head());
      }
      if (!design && !starting && ticket.responseVersion() == 0) {
        final Optional<TicketMergeDbo> rework = execution.store().merges()
            .find(ticket.id(), TicketMergeDbo.key(ticket.id()))
            .filter(merge -> merge.reworkExchange().isPresent());
        if (rework.isPresent()) {
          final MergeRefs previous = rework.orElseThrow().inputs()
              .filter(refs -> source.branches().testingBranch().filter(refs.targetBranch()::equals)
                  .isPresent()).orElseThrow(GitFailure.REWORK_INPUT_CHANGED::failure);
          try (final Span ignored = execution.timer().measure(Phase.SYNC)) {
            return Optional.of(git.rework(board, checkout, previous, source.commit()));
          }
        }
      }
      return Optional.of(checkout);
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not open ticket workspace for {}", ticket.id(), e);
      final PromptWork work = PromptWork.builder().targetRef(Optional.of(source.commit())).build();
      final Invocation invocation = design
          ? new Invocation(PromptType.DESIGN, work, ticket.suggestedDesignEngine(), directory)
          : new Invocation(ticket.ticketSubState().orElseThrow()
              == TicketStatus.RUNNING.substate().MICRO_IMPLEMENTATION
              ? PromptType.MICRO_IMPLEMENTATION : PromptType.IMPLEMENTATION, work,
              ticket.suggestedImplementationEngine(), directory);
      attempts.reject(execution, ticket, invocation, RepositoryStep.CHECKOUT_FAILED, e);
      return Optional.empty();
    }
  }
}

package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.github.GitHubAppException;

/** Record agent publications and finish older, Canai-managed publications during recovery. */
@Component
@RequiredArgsConstructor
class TestingHandoff {
  private final BoardBaseService boards;
  private final GitMerges merges;
  private final GitTicketWorkspace git;
  private final TicketStageHooks hooks;
  private final TicketPublication publication;

  void recorded(TicketExecution execution, Checkout checkout, Result result,
      Optional<String> source, Optional<String> target, Optional<String> published,
      Optional<UUID> knowledge, List<ReportScreenshot> images) throws IOException {
    final String tip = source.orElse(checkout.head());
    final Optional<MergeRefs> inputs = published.isEmpty() ? Optional.empty()
        : Optional.of(new MergeRefs(checkout.branch(), tip, publication.testingBranch(execution),
            target.orElseThrow(), Optional.empty()));
    final Optional<UUID> report = result.reply() instanceof PromptReply.Implementation work
        ? work.report().map(value -> result.request().id()) : Optional.empty();
    final TicketMergeDbo receipt = TicketSource.checkpoint(result, tip).toBuilder()
        .inputs(inputs).verified(published).knowledgeExchange(knowledge).reportExchange(report)
        .reviewOnly(published.isEmpty())
        .publicationIteration(Optional.of(execution.ticket().responseVersion() + 1)).build();
    execution.owned(() -> {
      if (TestingSession.active(execution).filter(receipt::equals).isPresent()) {
        return execution.ticket();
      }
      return execution.store().beginIntegration(execution.ticket(), receipt, images,
          ImplementationEvidence.from(result, receipt.implementation().orElseThrow()));
    });
    TicketExecution.checkInterrupted();
    if (published.isPresent()) {
      hooks.run(execution, TicketHook.END_IMPLEMENTATION,
          TicketStepHistory.transition(execution).ticketVersion(), checkout.directory(),
          PromptWork.builder().sourceRef(source).targetRef(published)
              .boardCheckout(Optional.of(execution.store().checkout().toString())).build());
    }
    publication.recorded(execution, checkout.directory(), receipt);
  }

  void review(TicketExecution execution, Path board, Checkout checkout, Result result,
      PromptReply.Implementation work, Optional<UUID> knowledge, List<ReportScreenshot> images)
      throws IOException {
    final TicketMergePlan plan = new TicketMergePlan(execution, board, boards, merges);
    final UUID exchange = result.request().id();
    final AttemptDiagnostics attempt = new AttemptDiagnostics(execution.id(), exchange,
        result.diagnostics().stage(), work.source(), work.target());
    try {
      final TicketMergeDbo saved = TestingSession.active(execution)
          .orElseThrow(GitFailure.CHECKPOINT_MISSING::failure);
      final String source = work.source().orElseThrow();
      final MergeRefs refs = saved.inputs().filter(input -> source.equals(input.source())
          && work.target().orElseThrow().equals(input.target()))
          .orElseThrow(GitFailure.CHECKPOINT_CHANGED::failure);
      git.requireReviewed(new Checkout(checkout.directory(), checkout.branch(), refs.source(),
          checkout.base()));
      final ImplementationRevision revision = new ImplementationRevision(exchange, refs.source());
      final List<AiTestDbo> tests = ImplementationEvidence.from(result, revision);
      if (!ImplementationEvidence.current(execution, tests)) {
        throw GitFailure.CHECKPOINT_CHANGED.failure();
      }
      final boolean failed = tests.stream().anyMatch(test -> test.verdict()
          == AiTestDbo.Verdict.FAILED);
      final boolean recovering = saved.verified().isPresent();
      if (recovering && (failed || !saved.implementation().equals(Optional.of(revision)))) {
        throw GitFailure.PRIOR_PUBLICATION_UNCONFIRMED.failure();
      }
      final Optional<String> verified = failed ? Optional.empty()
          : saved.verified().or(() -> Optional.of(merges.integrated(board, refs)));
      if (!recovering) {
        final TicketMergeDbo staged = saved.toBuilder().knowledgeExchange(knowledge)
            .implementation(Optional.of(revision)).reportExchange(Optional.of(exchange))
            .verified(verified).publicationIteration(failed ? Optional.empty()
                : saved.publicationIteration()).build();
        execution.owned(() -> {
          if (!saved.equals(plan.checkpoint())) {
            throw GitFailure.CHECKPOINT_CHANGED.failure();
          }
          final TicketDbo ticket = execution.ticket();
          final TicketDbo next = failed ? ticket.toBuilder().ready(false)
              .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build()
              : ticket;
          return execution.store().beginIntegration(next, staged, images, tests);
        });
      }
      if (failed) {
        hooks.run(execution, TicketHook.END_IMPLEMENTATION,
            TicketStepHistory.transition(execution).ticketVersion(), checkout.directory(),
            PromptWork.builder().sourceRef(work.source()).targetRef(work.target()).build());
        return;
      }
      if (publication.reviewed(plan, refs, verified.orElseThrow(), recovering)) {
        complete(execution, board, checkout, result, verified.orElseThrow(), knowledge, images);
      }
    } catch (final GitCheckoutException | GitHubAppException failure) {
      TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED.diagnostic(
          attempt, failure, TestingSession.active(execution).flatMap(TicketMergeDbo::verified)));
    }
  }

  void complete(TicketExecution execution, Path board, Checkout checkout, Result result,
      String head, Optional<UUID> knowledge, List<ReportScreenshot> images) throws IOException {
    final TicketMergePlan plan = new TicketMergePlan(execution, board, boards, merges);
    final MergeRefs refs;
    try {
      final TicketMergeDbo saved = TestingSession.active(execution)
          .filter(item -> item.verified().filter(head::equals).isPresent())
          .orElseThrow(GitFailure.CHECKPOINT_CHANGED::failure);
      refs = saved.inputs().orElseThrow();
      git.requireReviewed(new Checkout(checkout.directory(), checkout.branch(), refs.source(),
          checkout.base()));
      if (result.reply() instanceof PromptReply.MicroImplementation micro
          && !git.changedFiles(board, refs.target(), refs.source()).stream().sorted().toList()
          .equals(micro.reviewedFiles().stream().sorted().toList())) {
        throw GitFailure.CHECKPOINT_CHANGED.failure();
      }
      final UUID exchange = result.request().id();
      final ImplementationRevision revision = new ImplementationRevision(exchange, refs.source());
      final TicketMergeDbo staged = saved.toBuilder().knowledgeExchange(knowledge)
          .implementation(Optional.of(revision))
          .reportExchange(result.reply() instanceof PromptReply.Implementation
              ? Optional.of(exchange) : Optional.empty()).build();
      execution.owned(() -> {
        if (!saved.equals(plan.checked(refs, head))) {
          throw GitFailure.CHECKPOINT_CHANGED.failure();
        }
        // Recovery may replay the same reply after the evidence transaction committed.
        if (staged.equals(saved)) {
          return execution.ticket();
        }
        return execution.store().beginIntegration(execution.ticket(), staged, images,
            ImplementationEvidence.from(result, revision));
      });
    } catch (final GitCheckoutException e) {
      TicketStepOutcome.fail(execution, RepositoryStep.PUBLICATION_FAILED
          .diagnostic(result.diagnostics(), e, Optional.of(head)));
      return;
    }
    hooks.run(execution, TicketHook.END_IMPLEMENTATION,
        TicketStepHistory.transition(execution).ticketVersion(), checkout.directory(),
        PromptWork.builder().sourceRef(Optional.of(refs.source())).targetRef(Optional.of(head))
            .boardCheckout(Optional.of(execution.store().checkout().toString())).build());
    publication.complete(plan, checkout.directory(), refs, head, List.of(), result.diagnostics(),
        true);
  }
}

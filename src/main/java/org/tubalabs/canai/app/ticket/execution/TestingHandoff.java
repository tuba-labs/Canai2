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
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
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

/** Match the final reply with the pre-push checkpoint, then confirm history before handoff. */
@Component
@RequiredArgsConstructor
class TestingHandoff {
  private final BoardBaseService boards;
  private final GitMerges merges;
  private final GitTicketWorkspace git;
  private final TicketStageHooks hooks;
  private final TicketPublication publication;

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

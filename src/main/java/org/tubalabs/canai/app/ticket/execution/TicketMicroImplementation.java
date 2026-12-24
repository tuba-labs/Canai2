package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
class TicketMicroImplementation {
  private final TicketWorkspace workspaces;
  private final TicketStepHistory history;
  private final TicketStageHooks hooks;
  private final TicketSource sources;
  private final TestingHandoff handoff;
  private final TicketRunFiles files;

  Optional<MicroMerge> run(TicketExecution execution, Path board, Checkout checkout)
      throws IOException {
    final TicketDbo ticket = execution.ticket();
    final Optional<TicketMergeDbo> saved = execution.store().merges().find(ticket.id(),
        TicketMergeDbo.key(ticket.id()));
    if (saved.isPresent() && saved.get().publicationIteration().isEmpty()) {
      // Once the source is checkpointed, never replace it or re-run the cosmetic change.
      final TicketMergeDbo merge = saved.orElseThrow();
      if (execution.store().currentRetry(ticket.id()).isPresent()
          || TicketStepHistory.reusableReply(execution, ticket)
          .filter(reply -> MicroMerge.matches(merge, reply.request())).isEmpty()) {
        MicroMerge.queueAssessment(execution);
        return Optional.empty();
      }
      return Optional.of(new MicroMerge(merge, checkout.base()));
    }
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final PromptWork context = PromptWork.builder()
        .progress(history.implementationProgress(execution, ticket))
        .boardCheckout(Optional.of(execution.store().checkout().toString()))
        .sourceRef(Optional.of(checkout.head())).build();
    final Optional<Result> attempt = workspaces.implement(execution, ticket, board, checkout, entry,
        PromptType.MICRO_IMPLEMENTATION, context);
    if (attempt.isEmpty()) {
      return Optional.empty();
    }
    final Result result = attempt.orElseThrow();
    if (result.reply() instanceof PromptReply.Escalation) {
      MicroMerge.escalate(execution);
      return Optional.empty();
    }
    if (!(result.reply() instanceof PromptReply.MicroImplementation work)) {
      TicketStepOutcome.park(execution, result);
      return Optional.empty();
    }
    if (work.testingCommit().isPresent()) {
      final Optional<List<ReportScreenshot>> images = files.screenshots(execution, result,
          work.images());
      if (images.isPresent() && work.source().isPresent()) {
        handoff.recorded(execution, checkout, result, work.source(), work.target(),
            work.testingCommit(), Optional.empty(), images.orElseThrow());
      } else if (images.isPresent()) {
        handoff.complete(execution, board, checkout, result, work.testingCommit().orElseThrow(),
            Optional.empty(), images.orElseThrow());
      }
      return Optional.empty();
    }
    // Recover an implementation reply recorded before in-turn publication.
    final Optional<String> source = sources.publish(execution, board, checkout, result);
    if (source.isEmpty()) {
      return Optional.empty();
    }
    hooks.run(execution, TicketHook.END_IMPLEMENTATION, entry, checkout.directory(), context);
    TicketExecution.checkInterrupted();
    final TicketMergeDbo merge = TicketSource.checkpoint(result, source.orElseThrow());
    execution.owned(() -> execution.store().beginIntegration(execution.ticket(), merge));
    return Optional.of(new MicroMerge(merge, checkout.base()));
  }
}

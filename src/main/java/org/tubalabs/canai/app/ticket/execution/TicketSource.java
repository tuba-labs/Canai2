package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

/** Publish the isolated ticket branch and bind it to the reviewed exchange. */
@Component
@RequiredArgsConstructor
@Slf4j
class TicketSource {
  private final GitTicketWorkspace git;
  private final DependencyGate dependencies;

  static TicketMergeDbo checkpoint(Result result, String source) {
    final TicketId id = result.request().ticketId();
    final ImplementationRevision revision =
        new ImplementationRevision(result.request().id(), source);
    return new TicketMergeDbo(id, TicketMergeDbo.key(id), source, Optional.empty(),
        Optional.empty()).toBuilder().implementation(Optional.of(revision)).build();
  }

  Optional<String> publish(TicketExecution execution, Path board, Checkout checkout,
      Result result) {
    final String source;
    try {
      synchronized (execution.store().dependencies()) {
        if (!dependencies.allows(execution)) {
          return Optional.empty();
        }
        execution.owned(() -> null);
        source = git.publish(board, checkout, "Implement ticket " + execution.id().value());
      }
      if (result.reply() instanceof PromptReply.MicroImplementation micro
          && !matchesReview(board, checkout, source, micro)) {
        MicroMerge.escalate(execution);
        return Optional.empty();
      }
      if (execution.store().tested(execution.id(), execution.ticket().responseVersion())
          .map(TicketMergeDbo::source).filter(source::equals).isPresent()) {
        throw GitFailure.NO_CORRECTION.mismatch(source, source);
      }
      return Optional.of(source);
    } catch (final GitCheckoutException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw e;
      }
      log.warn("Could not publish the implementation for {}", execution.id(), e);
      TicketStepOutcome.fail(execution, RepositoryStep.IMPLEMENTATION_FAILED
          .diagnostic(result.diagnostics(), e, Optional.empty()));
      return Optional.empty();
    }
  }

  private boolean matchesReview(Path board, Checkout checkout, String source,
      PromptReply.MicroImplementation micro) {
    return git.changedFiles(board, checkout.base(), source).stream().sorted().toList()
        .equals(micro.reviewedFiles().stream().sorted().toList());
  }
}

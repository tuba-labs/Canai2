package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.ImplementationVerification;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Resolve only the implementation that published this source, regardless of merge retries. */
@Component
@RequiredArgsConstructor
class MergeVerification {
  private final BoardPromptManager prompts;

  Optional<ImplementationVerification> forMerge(TicketMergePlan plan, MergeRefs refs) {
    final TicketExecution execution = plan.execution();
    return execution.store().readSnapshot(execution.id(), () -> {
      final TicketMergeDbo merge = plan.checkpoint();
      if (merge.inputs().filter(refs::equals).isEmpty()) {
        return Optional.empty();
      }
      return merge.implementation().filter(revision -> refs.source().equals(revision.source()))
          .flatMap(revision -> load(execution, revision));
    });
  }

  private Optional<ImplementationVerification> load(TicketExecution execution,
      ImplementationRevision revision) {
    return execution.store().prompts().find(execution.id(), revision.exchange())
        .filter(saved -> saved.type() == PromptType.MICRO_IMPLEMENTATION
            || saved.type() == PromptType.IMPLEMENTATION
            || saved.type() == PromptType.IMPLEMENTATION_RESUME)
        .flatMap(request -> execution.store().promptResponses()
            .find(execution.id(), revision.exchange())
            .filter(TicketPromptResponseDbo::successfullyCalled)
            .flatMap(response -> summary(request, response.message())))
        .map(summary -> new ImplementationVerification(revision.exchange(), revision.source(),
            summary));
  }

  private Optional<String> summary(TicketPromptRequestDbo request, String message) {
    try {
      final PromptReply reply = prompts.validateSaved(request, message);
      if (reply instanceof PromptReply.MicroImplementation micro) {
        return Optional.of(micro.evidence());
      }
      if (reply instanceof PromptReply.Implementation work
          && !work.summary().isBlank()) {
        return Optional.of(work.summary());
      }
    } catch (final InvalidPromptReplyException e) {
      // Unusable evidence calls for focused checks, even on a clean merge.
      return Optional.empty();
    }
    return Optional.empty();
  }
}

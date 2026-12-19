package org.tubalabs.canai.board.ticket.advice;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.diagnostic.TicketExplanation;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

/** Snapshot the current blocker under the ticket lock. Never hold it during a model turn. */
public record AdviceContext(String evidence, Optional<TicketPromptExchange> origin) {
  public static AdviceContext read(TicketGitRepoStorage store, AdviceTopic topic,
      BoardBranches branches, BiFunction<TicketPromptRequestDbo, String, PromptReply> validate) {
    return store.readConsistently(topic.ticket(), () -> {
      final TicketMetadata ticket = store.metadata(topic.ticket());
      final AdviceEvidence facts = new AdviceEvidence(store, ticket, branches);
      final TicketDiagnostics diagnostics = new TicketDiagnostics(store);
      final Optional<TicketCancellationDbo> cleanup = store.cancellations().current(ticket.id());
      if (cleanup.isPresent()) {
        final TicketCancellationDbo job = cleanup.filter(TicketCancellationDbo::failed)
            .filter(item -> item.exchange().equals(Optional.of(topic.reference())))
            .filter(item -> topic.question().isEmpty()).orElseThrow(AdviceContext::changed);
        return facts.failure(topic.reference(), diagnostics.cleanup(job).orElseThrow(),
            Optional.of(job.explanation()),
            job.state() == TicketCancellationDbo.State.INVALID_REPLY);
      }
      final TicketBlocker blocker = store.blocker(ticket.id())
          .filter(item -> item.reference().equals(topic.reference()))
          .orElseThrow(AdviceContext::changed);
      if (blocker.kind() == TicketBlocker.Kind.INTERVIEW) {
        final UUID id = topic.question().orElseThrow(AdviceContext::changed);
        final TicketInputQuestionDbo question = store.inputQuestions()
            .find(ticket.id(), blocker.reference(), id).orElseThrow(AdviceContext::changed);
        final TicketInputDbo round = store.input().current(ticket.id()).orElseThrow();
        final Optional<TicketPromptExchange> origin = round.originatingExchange()
            .filter(exchange -> round.id().equals(TicketInputDbo.roundId(ticket.id(),
                round.sequence(), exchange)))
            .flatMap(exchange -> store.originatingReply(ticket.id(), exchange))
            .filter(exchange -> matches(store, round, exchange.request().id(), validate));
        return new AdviceContext(facts.question(round, question), origin);
      }
      if (topic.question().isPresent()) {
        throw changed();
      }
      final TicketExplanation explanation = diagnostics.explain(ticket, blocker).orElseThrow();
      final Optional<TicketWorkFailureDbo> failure = store.prompts()
          .workFailure(ticket.id(), topic.reference());
      final Optional<String> reason = failure.map(TicketWorkFailureDbo::explanation)
          .or(() -> store.prompts().invalidReply(ticket.id(), topic.reference())
              .map(item -> item.reason()))
          .or(() -> store.promptResponses().find(ticket.id(), topic.reference())
              .filter(response -> !response.successfullyCalled())
              .map(TicketPromptResponseDbo::message));
      final boolean later = blocker.kind() == TicketBlocker.Kind.INVALID_REPLY
          || failure.filter(item -> item.kind() == TicketWorkFailureDbo.Kind.VERIFICATION)
              .isPresent();
      return facts.failure(topic.reference(), explanation, reason, later);
    });
  }

  private static boolean matches(TicketGitRepoStorage store, TicketInputDbo round, UUID exchange,
      BiFunction<TicketPromptRequestDbo, String, PromptReply> validate) {
    try {
      final List<String> questions = store.inputQuestions().list(round.ticketId(), round.id())
          .stream().map(TicketInputQuestionDbo::question).toList();
      return store.prompts().find(round.ticketId(), exchange)
          .flatMap(request -> store.promptResponses().find(round.ticketId(), exchange)
              .map(response -> validate.apply(request, response.message())))
          .filter(reply -> reply instanceof PromptReply.Questions saved
              && saved.questions().equals(questions)).isPresent();
    } catch (final InvalidPromptReplyException | TicketDataException invalid) {
      return false;
    }
  }

  private static TicketOptimisticLockingException changed() {
    return new TicketOptimisticLockingException("This Needs input blocker has changed.");
  }
}

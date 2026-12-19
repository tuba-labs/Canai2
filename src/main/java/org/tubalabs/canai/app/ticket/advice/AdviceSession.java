package org.tubalabs.canai.app.ticket.advice;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.ticket.advice.AdviceContext;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessThread;

record AdviceSession(EngineChoice engine, Optional<HarnessThread> thread) {
  static Optional<AdviceSession> saved(String board, AdviceTopic topic, AdviceContext context,
      Conversation chat, TicketSessionStore sessions) {
    final Optional<ExchangeDbo> previous = chat.lastAnswer();
    if (previous.isPresent()) {
      final ExchangeDbo answer = previous.get();
      return answer.thread().filter(id -> sessions.ownsAdvice(board, topic, id))
          .map(id -> new AdviceSession(answer.engine().orElseThrow(),
              Optional.of(new HarnessThread(id, false))));
    }
    return context.origin().flatMap(exchange -> {
      final EngineChoice choice = exchange.response().orElseThrow().usedEngine()
          .orElse(exchange.request().requestedEngine());
      return sessions.verified(board, exchange)
          .map(id -> new AdviceSession(choice, Optional.of(new HarnessThread(id, true))));
    });
  }

  boolean fork() {
    return thread.filter(HarnessThread::fork).isPresent();
  }

  boolean resume() {
    return thread.isPresent() && !fork();
  }

  UUID validate(HarnessResult result) {
    final UUID id = result.threadId().orElseThrow(() -> new AgentException("Missing session."));
    if (id.equals(new UUID(0, 0))
        || thread.filter(saved -> saved.id().equals(id) == saved.fork()).isPresent()
        || result.usedEngine().filter(used -> !engine.harness().equals(used.harness()))
            .isPresent()) {
      throw new AgentException("Unexpected advice session.");
    }
    return id;
  }
}

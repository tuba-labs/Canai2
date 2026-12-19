package org.tubalabs.canai.app.ticket.advice;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.advice.AdviceSubject;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessThread;

/** Board history is editable. Only a successful local turn can authorize a single resume. */
@Component
final class AdviceThreads {
  private final Map<UUID, Owner> owners = new ConcurrentHashMap<>();

  Optional<HarnessThread> take(String board, BlockerMessageDbo last, EngineChoice choice) {
    return last.thread().filter(id -> last.answer().isPresent() && last.engine().equals(choice))
        .filter(id -> owners.remove(id, new Owner(board, last.subject(), last.id(), choice)))
        .map(id -> new HarnessThread(id, false));
  }

  void remember(String board, BlockerMessageDbo turn, Optional<HarnessThread> resumed, UUID id) {
    if (resumed.isPresent() && !resumed.get().id().equals(id)) {
      throw new AgentException("The Design engine returned a different advice thread.");
    }
    final Owner owner = new Owner(board, turn.subject(), turn.id(), turn.engine());
    if (owners.putIfAbsent(id, owner) != null) {
      owners.remove(id);
      throw new AgentException("The Design engine returned a duplicate advice thread.");
    }
  }

  private record Owner(String board, AdviceSubject subject, UUID exchange, EngineChoice engine) {
  }
}

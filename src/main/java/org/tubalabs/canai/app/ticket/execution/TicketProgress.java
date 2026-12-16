package org.tubalabs.canai.app.ticket.execution;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Live attempts only. Progress updates never change persisted ticket state or activity. */
@Component
public final class TicketProgress {
  private final Map<Key, Attempt> active = new ConcurrentHashMap<>();

  void start(String board, TicketPromptRequestDbo request, HarnessRun run) {
    if (request.type().reportsProgress()) {
      active.put(new Key(board, request.ticketId()), new Attempt(request.type(), run));
    }
  }

  void stop(String board, TicketPromptRequestDbo request, HarnessRun run) {
    active.remove(new Key(board, request.ticketId()), new Attempt(request.type(), run));
  }

  public Map<String, Estimate> forBoard(String board) {
    final Map<String, Estimate> estimates = new HashMap<>();
    active.forEach((key, attempt) -> {
      if (key.boardId().equals(board)) {
        final OptionalInt value = attempt.run().progress();
        if (value.isPresent() && active.get(key) == attempt) {
          estimates.put(key.ticketId().value(), new Estimate(attempt.type(), value.getAsInt()));
        }
      }
    });
    return Map.copyOf(estimates);
  }

  private record Attempt(PromptType type, HarnessRun run) {
  }

  public record Estimate(PromptType step, int percent) {
  }
}

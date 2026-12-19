package org.tubalabs.canai.app.ticket.execution;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Live attempts only. Progress updates never change persisted ticket state or activity. */
@Component
@RequiredArgsConstructor
public final class TicketProgress {
  private final ResourceLeaseManager leases;
  private final Map<Key, Attempt> active = new ConcurrentHashMap<>();

  void start(String board, TicketPromptRequestDbo request, HarnessRun run) {
    if (request.type().reportsProgress()) {
      active.put(new Key(board, request.ticketId()), new Attempt(request, run));
    }
  }

  void stop(String board, TicketPromptRequestDbo request, HarnessRun run) {
    active.remove(new Key(board, request.ticketId()), new Attempt(request, run));
  }

  public Optional<RunTiming> timing(String board, TicketId ticket, UUID exchange) {
    final Attempt attempt = active.get(new Key(board, ticket));
    return attempt != null && attempt.exchange().equals(exchange)
        ? attempt.run().timing() : Optional.empty();
  }

  public Map<String, Estimate> forBoard(String board) {
    final Map<UUID, Integer> positions = leases.positions(board);
    final Map<String, Estimate> estimates = new HashMap<>();
    active.forEach((key, attempt) -> {
      if (key.boardId().equals(board)) {
        final Integer position = positions.get(attempt.exchange());
        final OptionalInt value = position == null ? attempt.run().progress() : OptionalInt.empty();
        if ((position != null || value.isPresent()) && active.get(key) == attempt) {
          estimates.put(key.ticketId().value(), new Estimate(attempt.type(),
              value.isPresent() ? value.getAsInt() : null, position, attempt.startedAtMs()));
        }
      }
    });
    return Map.copyOf(estimates);
  }

  private record Attempt(UUID exchange, PromptType type, HarnessRun run, long startedAtMs) {
    Attempt(TicketPromptRequestDbo request, HarnessRun run) {
      this(request.id(), request.type(), run, request.timestamp().toInstant().toEpochMilli());
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Estimate(PromptType step, Integer percent, Integer queuePosition,
                         @JsonIgnore long startedAtMs) {
  }
}

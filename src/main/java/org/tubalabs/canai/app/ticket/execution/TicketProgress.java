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
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskSummary;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Live attempts only. Progress updates never change persisted ticket state or activity. */
@Component
@RequiredArgsConstructor
public final class TicketProgress {
  private final ResourceLeaseManager leases;
  private final Map<Key, Attempt> active = new ConcurrentHashMap<>();
  private final Map<Key, String> mergeRetries = new ConcurrentHashMap<>();

  private final Map<Key, UUID> verifying = new ConcurrentHashMap<>();

  void retrying(Key key, String label) {
    mergeRetries.put(key, label);
  }

  void endRetry(Key key) {
    mergeRetries.remove(key);
  }

  boolean awaitBuild(TicketExecution execution, UUID exchange, ResourceLeaseManager.Run run)
      throws InterruptedException {
    final Key key = new Key(execution.board().id(), execution.id());
    verifying.put(key, exchange);
    try {
      return run.acquire().isPresent();
    } finally {
      verifying.remove(key, exchange);
    }
  }

  void start(String board, TicketPromptRequestDbo request, HarnessRun run) {
    start(board, request, run, Optional.empty());
  }

  void start(String board, TicketPromptRequestDbo request, HarnessRun run,
      Optional<SubtaskSummary> subtasks) {
    if (WorkStage.counts(request.type()) || request.type() == PromptType.TICKET_CLASSIFICATION) {
      active.put(new Key(board, request.ticketId()), new Attempt(request.id(), request.type(), run,
          request.timestamp().toInstant().toEpochMilli(), subtasks));
    }
  }

  void stop(String board, TicketPromptRequestDbo request, HarnessRun run) {
    active.computeIfPresent(new Key(board, request.ticketId()), (key, attempt) ->
        attempt.run() == run && attempt.exchange().equals(request.id()) ? null : attempt);
  }

  public Optional<UUID> running(String board, TicketId ticket) {
    return Optional.ofNullable(active.get(new Key(board, ticket))).map(Attempt::exchange);
  }

  public Optional<RunTiming> timing(String board, TicketId ticket, UUID exchange) {
    return measurement(board, ticket, exchange).map(RunMeasurement::timing);
  }

  public Optional<RunMeasurement> measurement(String board, TicketId ticket, UUID exchange) {
    final Attempt attempt = active.get(new Key(board, ticket));
    return attempt != null && attempt.exchange().equals(exchange)
        ? RunMeasurement.read(attempt.run()) : Optional.empty();
  }

  public Map<String, Estimate> forBoard(String board) {
    return estimates(board, leases.positions(board));
  }

  public Map<String, Estimate> observe(String board) {
    return estimates(board, leases.observePositions(board));
  }

  private Map<String, Estimate> estimates(String board, Map<UUID, Integer> positions) {
    final Map<String, Estimate> estimates = new HashMap<>();
    active.forEach((key, attempt) -> {
      if (key.boardId().equals(board) && attempt.type().reportsProgress()) {
        final Integer position = positions.get(attempt.exchange());
        final OptionalInt value = position == null ? attempt.run().progress() : OptionalInt.empty();
        final String retry = mergeRetries.get(key);
        if (position != null || value.isPresent() || retry != null
            || attempt.subtasks().isPresent()) {
          final Activity activity = attempt.run().activity()
              .map(live -> Activity.from(live, position == null)).orElse(null);
          if (active.get(key) != attempt) {
            return;
          }
          estimates.put(key.ticketId().value(), new Estimate(attempt.type(),
              value.isPresent() ? value.getAsInt() : null, position, attempt.startedAtMs(), retry,
              activity, attempt.subtasks().orElse(null)));
        }
      }
    });
    verifying.forEach((key, exchange) -> {
      final Integer position = positions.get(exchange);
      if (key.boardId().equals(board) && position != null) {
        estimates.put(key.ticketId().value(), new Estimate(PromptType.REPAIR, null, position, 0));
      }
    });
    return Map.copyOf(estimates);
  }

  private record Attempt(UUID exchange, PromptType type, HarnessRun run, long startedAtMs,
                         Optional<SubtaskSummary> subtasks) {
  }

  public record Activity(String label, long startedAtMs, String status,
                         @JsonIgnore WhipReaction whip) {
    public Activity(String label, long startedAtMs, String status) {
      this(label, startedAtMs, status, null);
    }

    static Activity from(LiveActivity live, boolean eligible) {
      return new Activity(live.activity().label(), live.startedAtMs(),
          live.status().filter(Activity::safe).orElse(null),
          live.whip().filter(reaction -> eligible && reaction.lines().stream()
              .allMatch(Activity::safe)).orElse(null));
    }

    private static boolean safe(String text) {
      return EvidenceText.safe(text).equals(text);
    }
  }

  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record Estimate(PromptType step, Integer percent, Integer queuePosition,
                         @JsonIgnore long startedAtMs, String mergeRetry, Activity activity,
                         SubtaskSummary subtasks) {
    public Estimate(PromptType step, Integer percent, Integer queuePosition, long startedAtMs,
        String mergeRetry, Activity activity) {
      this(step, percent, queuePosition, startedAtMs, mergeRetry, activity, null);
    }

    public Estimate(PromptType step, Integer percent, Integer queuePosition, long startedAtMs) {
      this(step, percent, queuePosition, startedAtMs, null, null);
    }
  }
}

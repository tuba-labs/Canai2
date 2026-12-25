package org.tubalabs.canai.integration.ai.codex.timing;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.tubalabs.canai.integration.ai.McpConnection.ResourceWait;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.codex.timing.TimingIntervals.Activity;

/** Correlates monotonic stdout arrival times with Codex's Unix sampling timestamps. */
public final class CodexTiming {
  private final TimingIntervals intervals = new TimingIntervals();
  private final Map<String, Command> running = new HashMap<>();
  private final Optional<Supplier<List<ResourceWait>>> waits;
  private final long epochMs = System.currentTimeMillis();
  private final long origin = System.nanoTime();
  private Optional<Instant> firstRequest = Optional.empty();
  private OptionalLong inference = OptionalLong.empty();
  private Optional<LiveActivity> current = Optional.empty();

  public CodexTiming() {
    this(Optional.empty());
  }

  public CodexTiming(Optional<Supplier<List<ResourceWait>>> waits) {
    this.waits = waits;
  }

  public long elapsedMs() {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - origin);
  }

  public synchronized void report(AgentActivity activity, Optional<String> status,
      Optional<WhipReaction> whip, long time) {
    final Optional<LiveActivity> same = current.filter(value -> value.activity() == activity);
    if (same.isEmpty()) {
      intervals.report(time, activity);
    }
    current = Optional.of(new LiveActivity(activity,
        same.map(LiveActivity::startedAtMs).orElse(epochMs + time), status, whip));
  }

  public synchronized void clearReaction() {
    current = current.map(live -> live.toBuilder().whip(Optional.empty()).build());
  }

  public synchronized Optional<LiveActivity> current() {
    return current;
  }

  public synchronized void command(JsonNode event, long time) {
    if ("turn.completed".equals(event.path("type").textValue())) {
      running.clear();
      return;
    }
    command(event.path("item"), event.path("type").asText(), time);
  }

  public synchronized void command(JsonNode item, String event, long time) {
    final String id = item.path("id").asText("");
    final String type = item.path("type").asText();
    if (id.isBlank() || !("command_execution".equals(type) || "commandExecution".equals(type))) {
      return;
    }
    switch (event) {
      case "item.started" -> {
        final boolean test = TestCommand.matches(item.path("command").asText(""));
        running.putIfAbsent(id, new Command(time, test ? Activity.TEST : Activity.COMMAND));
      }
      case "item.completed" -> {
        final Command start = running.remove(id);
        if (start != null) {
          intervals.add(start.activity(), start.time(), time);
        }
      }
      default -> { }
    }
  }

  synchronized void sample(long startMs, long endMs) {
    if (startMs >= epochMs && startMs <= epochMs + elapsedMs()
        && firstRequest.map(at -> startMs < at.toEpochMilli()).orElse(true)) {
      firstRequest = Optional.of(Instant.ofEpochMilli(startMs));
    }
    intervals.add(Activity.MODEL, startMs - epochMs, endMs - epochMs);
  }

  public synchronized Optional<Instant> firstModelRequest() {
    return firstRequest;
  }

  synchronized void inference(long milliseconds, boolean delta) {
    final long previous = delta ? inference.orElse(0) : 0;
    if (milliseconds >= 0 && milliseconds <= Long.MAX_VALUE - previous) {
      inference = OptionalLong.of(previous + milliseconds);
    }
  }

  /** A clean exit with a missing completion event leaves that command's duration unknown. */
  public RunTiming completed(long elapsed) {
    return measure(elapsed, false).timing();
  }

  public RunTiming snapshot(long elapsed) {
    return measure(elapsed, true).timing();
  }

  public synchronized RunMeasurement measure(long elapsed, boolean includeRunning) {
    final TimingIntervals snapshot = new TimingIntervals(intervals);
    if (includeRunning) {
      // Cancellation and timeouts can interrupt a command before item.completed arrives.
      for (final Command command : running.values()) {
        snapshot.add(command.activity(), command.time(), elapsed);
      }
    }
    for (final ResourceWait wait : waits.map(Supplier::get).orElseGet(List::of)) {
      snapshot.add(Activity.RESOURCE, wait.start().toEpochMilli() - epochMs,
          wait.end().toEpochMilli() - epochMs);
    }
    return snapshot.partition(elapsed, inference, waits.isPresent());
  }

  private record Command(long time, Activity activity) {
  }
}

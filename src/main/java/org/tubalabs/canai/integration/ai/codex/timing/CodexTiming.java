package org.tubalabs.canai.integration.ai.codex.timing;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.codex.timing.TimingIntervals.Activity;

/** Correlates monotonic stdout arrival times with Codex's Unix sampling timestamps. */
public final class CodexTiming {
  private final TimingIntervals intervals = new TimingIntervals();
  private final Map<String, Command> running = new HashMap<>();
  private final long epochMs = System.currentTimeMillis();
  private final long origin = System.nanoTime();
  private OptionalLong inference = OptionalLong.empty();

  public long elapsedMs() {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - origin);
  }

  public synchronized void command(JsonNode event, long time) {
    if ("turn.completed".equals(event.path("type").textValue())) {
      running.clear();
      return;
    }
    final JsonNode item = event.path("item");
    final String id = item.path("id").asText("");
    if (id.isBlank() || !"command_execution".equals(item.path("type").textValue())) {
      return;
    }
    switch (event.path("type").asText()) {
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
    intervals.add(Activity.MODEL, startMs - epochMs, endMs - epochMs);
  }

  synchronized void inference(long milliseconds, boolean delta) {
    final long previous = delta ? inference.orElse(0) : 0;
    if (milliseconds >= 0 && milliseconds <= Long.MAX_VALUE - previous) {
      inference = OptionalLong.of(previous + milliseconds);
    }
  }

  /** A clean exit with a missing completion event leaves that command's duration unknown. */
  public synchronized RunTiming completed(long elapsed) {
    return intervals.measure(elapsed, inference);
  }

  public synchronized RunTiming snapshot(long elapsed) {
    // Cancellation and timeouts can interrupt a command before item.completed arrives.
    final TimingIntervals snapshot = new TimingIntervals(intervals);
    for (final Command command : running.values()) {
      snapshot.add(command.activity(), command.time(), elapsed);
    }
    return snapshot.measure(elapsed, inference);
  }

  private record Command(long time, Activity activity) {
  }
}

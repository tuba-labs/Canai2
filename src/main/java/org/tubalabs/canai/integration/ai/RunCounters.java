package org.tubalabs.canai.integration.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.integration.ai.RunUsage.Sample;

/** Per launch. Keep only aggregate tool names and monotonic token deltas. */
public final class RunCounters {
  private final List<Sample> samples = new ArrayList<>();
  private final Set<String> completed = new HashSet<>();
  private final Map<String, Long> tools = new HashMap<>();
  private final Map<String, Long> skills = new HashMap<>();
  private final Map<String, Long> internal = new HashMap<>();
  private TokenUsage previous;
  private long failures;
  private RunCounters server;
  private volatile int repositoryBytes = -1;
  private volatile int instructionBytes;

  public void instructionBytes(int bytes) {
    instructionBytes = bytes;
  }

  public int instructionBytes() {
    return instructionBytes;
  }

  public void repositoryBytes(int bytes) {
    repositoryBytes = bytes;
  }

  public int repositoryBytes() {
    return repositoryBytes;
  }

  public synchronized void connect(RunCounters server) {
    this.server = server;
  }

  public synchronized void sample(long time, TokenUsage total) {
    total.since(previous == null ? TokenUsage.ZERO : previous).ifPresent(delta -> {
      if (previous == null || delta.inputTokens() != 0 || delta.outputTokens() != 0) {
        samples.add(new Sample(time, delta));
        previous = total;
      }
    });
  }

  public synchronized void internal(String name, boolean success) {
    internal.merge(name, 1L, Long::sum);
    if (!success) {
      failures++;
    }
  }

  public synchronized void tool(String id, String name, boolean failed) {
    if (valid(id, name)) {
      tools.merge(name, 1L, Long::sum);
      if (failed) {
        failures++;
      }
    }
  }

  public synchronized void skill(String id, String name) {
    if (valid(id, name)) {
      skills.merge(name, 1L, Long::sum);
    }
  }

  private boolean valid(String id, String name) {
    return id != null && !id.isBlank() && name != null && name.matches("[a-zA-Z0-9_.:-]{1,120}")
        && completed.add(id);
  }

  public synchronized RunUsage snapshot() {
    final RunUsage mcp = server == null ? RunUsage.EMPTY : server.snapshot();
    final Map<String, Long> all = new HashMap<>(tools);
    mcp.internal().forEach((name, count) -> all.put("canai." + name, count));
    return new RunUsage(List.copyOf(samples), all, server == null
        ? Map.copyOf(internal) : mcp.internal(), Map.copyOf(skills), failures + mcp.toolFailures());
  }
}

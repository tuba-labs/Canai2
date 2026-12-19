package org.tubalabs.canai.integration.ai;

/** One snapshot of occupied context and the effective window for that invocation. */
public record ContextUsage(long tokens, long capacity, boolean estimated) {
  public ContextUsage {
    if (tokens < 0 || capacity <= 0 || tokens > capacity) {
      throw new IllegalArgumentException("Invalid context usage.");
    }
  }
}

package org.tubalabs.canai.integration.ai;

import java.util.List;
import java.util.Map;

/** Measurements safe to retain across a managed run handover. */
public record RunUsage(List<Sample> samples, Map<String, Long> tools, Map<String, Long> internal,
                       Map<String, Long> skills, long toolFailures) {
  public static final RunUsage EMPTY = new RunUsage(List.of(), Map.of(), Map.of(), Map.of(), 0);

  /** Deltas, timestamped on receipt, never context occupancy. */
  public record Sample(long at, TokenUsage tokens) {
  }
}

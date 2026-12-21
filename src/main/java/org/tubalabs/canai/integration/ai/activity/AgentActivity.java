package org.tubalabs.canai.integration.ai.activity;

import java.util.Arrays;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
public enum AgentActivity {
  RESEARCHING("Researching"),
  PLANNING("Planning"),
  CODING("Coding"),
  RUNNING_TESTS("Running tests"),
  DIAGNOSING_FAILURES("Diagnosing failures"),
  RESOLVING_CONFLICTS("Resolving conflicts"),
  REVIEWING_CHANGES("Reviewing changes"),
  WRITING_DOCUMENTATION("Writing documentation"),
  OTHER("Other or unreported");

  private final String label;

  public static Optional<AgentActivity> parse(String value) {
    return Arrays.stream(values()).filter(activity -> activity.name().equalsIgnoreCase(value))
        .findFirst();
  }
}

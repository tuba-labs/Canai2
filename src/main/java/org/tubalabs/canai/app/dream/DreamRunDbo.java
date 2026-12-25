package org.tubalabs.canai.app.dream;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public record DreamRunDbo(UUID id, Instant at, String testing, String base, String history,
                          String after, String knowledge, String scope, String examined,
                          boolean autoApprove, Optional<DeepDreamDbo> discovery,
                          Optional<DreamTaskDbo> task) {
  public DreamRunDbo(UUID id, Instant at, String testing, String base, String history,
      String after, String knowledge, String scope, String examined, boolean autoApprove,
      Optional<DeepDreamDbo> discovery) {
    this(id, at, testing, base, history, after, knowledge, scope, examined, autoApprove,
        discovery, Optional.empty());
  }

  public DreamRunDbo(UUID id, Instant at, String testing, String base, String history,
      String after, String knowledge, String scope, String examined, boolean autoApprove) {
    this(id, at, testing, base, history, after, knowledge, scope, examined, autoApprove,
        Optional.empty());
  }

  public String heading() {
    return scope.lines().findFirst().orElse("");
  }

  String checkpoint() {
    return after.isEmpty() ? history : base;
  }
}

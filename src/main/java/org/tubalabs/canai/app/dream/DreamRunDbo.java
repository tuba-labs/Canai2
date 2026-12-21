package org.tubalabs.canai.app.dream;

import java.time.Instant;
import java.util.UUID;

public record DreamRunDbo(UUID id, Instant at, String testing, String base, String history,
                          String after, String knowledge, String scope, String examined,
                          boolean autoApprove) {
  String checkpoint() {
    return after.isEmpty() ? history : base;
  }
}

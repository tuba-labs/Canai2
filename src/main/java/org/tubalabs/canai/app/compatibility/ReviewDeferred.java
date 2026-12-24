package org.tubalabs.canai.app.compatibility;

import java.time.Instant;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

@RequiredArgsConstructor
@Getter
@Accessors(fluent = true)
public final class ReviewDeferred extends RuntimeException {
  private final Instant interruptedAt;
}

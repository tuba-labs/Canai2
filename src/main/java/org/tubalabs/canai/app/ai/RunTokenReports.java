package org.tubalabs.canai.app.ai;

import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Apply only advances, even when the last notification and completion are a minute apart. */
@RequiredArgsConstructor
@Slf4j
final class RunTokenReports implements Consumer<TokenUsage> {
  private final Consumer<TokenUsage> report;
  private TokenUsage previous;

  @Override
  public synchronized void accept(TokenUsage total) {
    try {
      total.since(previous == null ? TokenUsage.ZERO : previous).ifPresent(delta -> {
        if (previous == null || delta.inputTokens() > 0 || delta.outputTokens() > 0) {
          previous = total;
          report.accept(delta);
        }
      });
    } catch (final RuntimeException e) {
      // The observer can be called directly by the harness output reader.
      log.debug("Token report unavailable", e);
    }
  }
}

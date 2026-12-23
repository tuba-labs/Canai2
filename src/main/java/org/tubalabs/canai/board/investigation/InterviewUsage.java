package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Retain measurements from finished attempts, including retries, without caching responses. */
public record InterviewUsage(List<Attempt> attempts) {
  static InterviewUsage from(Stream<ExchangeDbo> exchanges) {
    return new InterviewUsage(exchanges.filter(exchange -> exchange.completed().isPresent())
        .map(exchange -> new Attempt(exchange.engine(), exchange.usage())).toList());
  }

  public record Attempt(Optional<EngineChoice> engine, Optional<TokenUsage> usage) {
  }
}

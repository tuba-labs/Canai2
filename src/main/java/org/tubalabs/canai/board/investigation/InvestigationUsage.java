package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Retain measurements from finished attempts, including retries, without caching responses. */
public record InvestigationUsage(List<Attempt> attempts) {
  static InvestigationUsage from(Stream<ExchangeDbo> exchanges) {
    return new InvestigationUsage(finished(exchanges).toList());
  }

  static Stream<Attempt> finished(Stream<ExchangeDbo> exchanges) {
    return exchanges.filter(exchange -> exchange.completed().isPresent())
        .map(exchange -> new Attempt(exchange.engine(), exchange.usage()));
  }

  public record Attempt(Optional<EngineChoice> engine, Optional<TokenUsage> usage) {
  }
}

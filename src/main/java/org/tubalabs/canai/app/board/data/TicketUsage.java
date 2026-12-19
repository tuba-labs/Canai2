package org.tubalabs.canai.app.board.data;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Reported tokens cover every attempt with telemetry, even when only some can be priced. */
public record TicketUsage(int attempts, int reported, int priced, Optional<TokenUsage> tokens,
                          boolean assumedUncached, boolean invalidCache,
                          boolean retrospective, Optional<TokenCharges> usd) {
  public static TicketUsage summarize(List<TicketRunEstimate> runs) {
    long input = 0;
    long output = 0;
    OptionalLong cached = OptionalLong.empty();
    boolean assumed = false;
    boolean invalid = false;
    boolean retrospective = false;
    int reported = 0;
    int priced = 0;
    Optional<TokenCharges> charges = Optional.empty();
    for (final TicketRunEstimate run : runs) {
      final Optional<TokenUsage> usage = run.exchange().response().flatMap(Response::tokenUse);
      if (usage.isEmpty()) {
        continue;
      }
      final TokenUsage tokens = usage.orElseThrow();
      reported++;
      input += tokens.inputTokens();
      output += tokens.outputTokens();
      if (tokens.cachedInputTokens().isEmpty()) {
        assumed = true;
      } else if (tokens.uncachedInputTokens() < 0) {
        invalid = true;
      } else {
        cached = OptionalLong.of(cached.orElse(0) + tokens.cachedInputTokens().getAsLong());
      }
      final Optional<TokenCharges> usd = run.usd();
      if (usd.isPresent()) {
        retrospective |= run.retrospective();
        final TokenCharges cost = usd.orElseThrow();
        charges = Optional.of(charges.map(cost::plus).orElse(cost));
        priced++;
      }
    }
    final Optional<TokenUsage> total = reported == 0 ? Optional.empty()
        : Optional.of(new TokenUsage(input, cached, output));
    return new TicketUsage(runs.size(), reported, priced, total, assumed, invalid,
        retrospective, charges);
  }

  public boolean partial() {
    return priced > 0 && priced < attempts;
  }
}

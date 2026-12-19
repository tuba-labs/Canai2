package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.http.TokenBreakdown.Row;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

class TokenBreakdownTest {
  @Test
  void roundsTheSumOfUnroundedComponentsOnce() {
    final TokenUsage tokens = new TokenUsage(1000, OptionalLong.of(800), 100);
    final TokenCost rates = TokenCost.perMillion(BigDecimal.valueOf(80), BigDecimal.valueOf(20),
        BigDecimal.valueOf(160));
    final TokenBreakdown display = TokenBreakdown.from(new TicketUsage(1, 1, 1,
        Optional.of(tokens), false, false, false, Optional.of(rates.breakdown(tokens))));
    assertThat(display.rows()).containsExactly(
        new Row("Uncached input", "200", "$0.02"),
        new Row("Cached input", "800", "$0.02"),
        new Row("Output", "100", "$0.02"));
    assertThat(display.totalTokens()).isEqualTo("1,100");
    assertThat(rates.estimate(tokens)).isEqualByComparingTo("0.048");
    assertThat(display.totalCost()).isEqualTo("$0.05");
  }
}

package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.QuotaAccount;

class QuotaDisplayTest {
  private static final Instant NOW = Instant.parse("2026-12-16T12:00:00Z");

  @Test
  void highlightsWeeklyBalanceAndDescribesEachWindowWithItsOwnReset() {
    final QuotaAccount account = new QuotaAccount(Optional.of("ChatGPT Pro 100"),
        Optional.of("alex@example.org"));
    final HarnessQuota shortWindow = new HarnessQuota.Percent("5h", BigDecimal.ZERO,
        Optional.of(NOW.plus(Duration.ofMinutes(75))), account);
    final HarnessQuota week = new HarnessQuota.Percent("7d", new BigDecimal("55.00"),
        Optional.of(NOW.plus(Duration.ofHours(119))), account);
    final QuotaDisplay display = QuotaDisplay.forHeader("OpenAI Codex",
        List.of(shortWindow, week), NOW);
    assertThat(display.label()).isEqualTo("55% left");
    assertThat(display.tooltip()).isEqualTo("""
        ChatGPT Pro 100
        alex@example.org
        7d 55% left · Resets in 4d 23h
        5h 0% left · Resets in 1h 15m""");
  }

  @Test
  void recalculatesCountdownFromCachedTimestampAndOmitsExpiredReset() {
    final List<HarnessQuota> balances = List.of(new HarnessQuota.Percent("7d", BigDecimal.ONE,
        Optional.of(NOW.plusSeconds(120)), QuotaAccount.UNKNOWN));
    assertThat(QuotaDisplay.forHeader("Codex", balances, NOW).tooltip()).endsWith("Resets in 2m");
    assertThat(QuotaDisplay.forHeader("Codex", balances, NOW.plusSeconds(65)).tooltip())
        .endsWith("Resets in <1m");
    assertThat(QuotaDisplay.forHeader("Codex", balances, NOW.plusSeconds(120)))
        .isEqualTo(new QuotaDisplay("1% left", "Codex\n7d 1% left"));
  }

  @Test
  void handlesMissingAllowancesAndTokenBalances() {
    assertThat(QuotaDisplay.forHeader("Codex", List.of(), NOW))
        .isEqualTo(new QuotaDisplay("Quota unavailable", "Codex"));
    assertThat(QuotaDisplay.forHeader("Other", List.of(new HarnessQuota.Tokens("", 1)), NOW))
        .isEqualTo(new QuotaDisplay("1 token left", "Other"));
  }
}

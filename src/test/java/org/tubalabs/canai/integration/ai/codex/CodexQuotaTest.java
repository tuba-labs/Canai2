package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.QuotaAccount;

class CodexQuotaTest {
  private final ObjectMapper json = new ObjectMapper();

  @Test
  void readsBothWindowsFromTheCodexBucketOverStdio(@TempDir Path directory) {
    final CodexCli cli = mock(CodexCli.class);
    when(cli.appServer()).thenReturn(FixtureCodex.command("quota", directory));
    final CodexHarness harness = new CodexHarness(cli, json, mock(CodexModelCatalog.class));
    final QuotaAccount account = new QuotaAccount(Optional.of("ChatGPT Pro 100"),
        Optional.of("alex@example.org"));
    assertThat(harness.remainingQuota()).containsExactly(
        new HarnessQuota.Percent("5h", BigDecimal.valueOf(73), Optional.empty(), account),
        new HarnessQuota.Percent("7d", BigDecimal.ZERO,
            Optional.of(Instant.ofEpochSecond(1800000000)), account));
  }

  @Test
  void retainsRateLimitsWhenAccountLookupFails(@TempDir Path directory) {
    final CodexQuotaQuery query = new CodexQuotaQuery(json);
    assertThat(query.read(FixtureCodex.command("quota-only", directory))).hasSize(2)
        .first().isEqualTo(new HarnessQuota.Percent("5h", BigDecimal.valueOf(73), Optional.empty(),
            new QuotaAccount(Optional.of("ChatGPT Plus"), Optional.empty())));
  }

  @Test
  void prefersUsernameAndIgnoresInvalidResetAndUnlimitedSpend() throws Exception {
    final JsonNode limits = json.readTree("""
        {"rateLimits":{"primary":{"usedPercent":45,"resetsAt":9223372036854775807},
         "individualLimit":{"limit":"unlimited","remainingPercent":100}}}
        """);
    final JsonNode account = json.readTree("""
        {"username":" alex ","email":"other@example.org","planType":"unknown"}
        """);
    assertThat(CodexRateLimits.remaining(limits, account)).containsExactly(
        new HarnessQuota.Percent("primary", BigDecimal.valueOf(55), Optional.empty(),
            new QuotaAccount(Optional.empty(), Optional.of("alex"))));
  }

  @Test
  void usesTheDefaultBucketAndOnlyReportsSuppliedPercentages() throws Exception {
    final JsonNode limits = json.readTree("""
        {"rateLimits":{"primary":{"usedPercent":-1},"secondary":{"usedPercent":99.5},
         "individualLimit":{"remainingPercent":64}}}
        """);
    assertThat(CodexRateLimits.remaining(limits, json.nullNode())).containsExactly(
        new HarnessQuota.Percent("secondary", new BigDecimal("0.5")),
        new HarnessQuota.Percent("Individual", BigDecimal.valueOf(64)));
    assertThat(CodexRateLimits.remaining(json.readTree("""
        {"rateLimits":{"primary":{"usedPercent":101},"credits":{"balance":"30.00"}}}
        """), json.nullNode())).isEmpty();
  }
}

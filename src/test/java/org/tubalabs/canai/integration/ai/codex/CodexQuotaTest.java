package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;

class CodexQuotaTest {
  private final ObjectMapper json = new ObjectMapper();

  @Test
  void readsBothWindowsFromTheCodexBucketOverStdio(@TempDir Path directory) {
    final CodexCli cli = mock(CodexCli.class);
    when(cli.appServer()).thenReturn(FixtureCodex.command("quota", directory));
    final CodexHarness harness = new CodexHarness(cli, json, mock(CodexModelCatalog.class));
    assertThat(harness.remainingQuota()).containsExactly(
        new HarnessQuota.Percent("5h", BigDecimal.valueOf(73)),
        new HarnessQuota.Percent("7d", BigDecimal.ZERO));
  }

  @Test
  void usesTheDefaultBucketAndOnlyReportsSuppliedPercentages() throws Exception {
    final JsonNode limits = json.readTree("""
        {"rateLimits":{"primary":{"usedPercent":-1},"secondary":{"usedPercent":99.5},
         "individualLimit":{"remainingPercent":64}}}
        """);
    assertThat(CodexRateLimits.remaining(limits)).containsExactly(
        new HarnessQuota.Percent("secondary", new BigDecimal("0.5")),
        new HarnessQuota.Percent("Individual", BigDecimal.valueOf(64)));
    assertThat(CodexRateLimits.remaining(json.readTree("""
        {"rateLimits":{"primary":{"usedPercent":101},"credits":{"balance":"30.00"}}}
        """))).isEmpty();
  }
}

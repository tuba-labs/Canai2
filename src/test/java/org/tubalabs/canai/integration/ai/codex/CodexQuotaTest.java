package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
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
  void retainsRateLimitsWhenAccountLookupFails() throws IOException {
    final String replies = """
        {"id":1,"result":{}}
        {"method":"account/updated","params":{}}
        {"id":2,"result":{"rateLimits":{"primary":{"usedPercent":1}},"rateLimitsByLimitId":{\
        "codex":{"planType":"plus","primary":{"usedPercent":27,"windowDurationMins":300},\
        "secondary":{"usedPercent":100,"windowDurationMins":10080,"resetsAt":1800000000}}}}}
        {"id":3,"error":{"code":-32601,"message":"Unavailable"}}
        """;
    final StringWriter requests = new StringWriter();
    final Process child = mock(Process.class);
    when(child.inputReader(UTF_8)).thenReturn(new BufferedReader(new StringReader(replies)));
    when(child.outputWriter(UTF_8)).thenReturn(new BufferedWriter(requests));
    final ProcessBuilder command = mock(ProcessBuilder.class);
    when(command.redirectError(ProcessBuilder.Redirect.DISCARD)).thenReturn(command);
    when(command.start()).thenReturn(child);
    final CodexQuotaQuery query = new CodexQuotaQuery(json, CodexLauncher.forPlatform(false));
    final QuotaAccount account = new QuotaAccount(Optional.of("ChatGPT Plus"), Optional.empty());
    assertThat(query.read(command)).containsExactly(
        new HarnessQuota.Percent("5h", BigDecimal.valueOf(73), Optional.empty(), account),
        new HarnessQuota.Percent("7d", BigDecimal.ZERO,
            Optional.of(Instant.ofEpochSecond(1800000000)), account));
    assertThat(requests.toString()).containsSubsequence("\"initialize\"", "\"initialized\"",
        "\"account/rateLimits/read\"", "\"account/read\"", "\"refreshToken\":false");
    verify(child).destroyForcibly();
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

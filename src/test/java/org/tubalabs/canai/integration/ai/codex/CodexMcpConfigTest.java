package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.McpConfigException;
import org.tubalabs.canai.integration.ai.McpEndpoint;

class CodexMcpConfigTest {
  private static final McpEndpoint BOARD =
      new McpEndpoint(URI.create("http://127.0.0.1:8081"), "canai");
  private final CodexMcpConfig config = new CodexMcpConfig(BOARD);

  @Test
  void publishesOnlyPublicConnectionDetails() {
    final String installed = config.appendTo("").orElseThrow();
    assertThat(installed).isEqualTo("""
        [mcp_servers.canai]
        url = "http://127.0.0.1:8081/mcp/boards/canai"
        bearer_token_env_var = "CANAI_MCP_TOKEN"
        """);
    assertThat(config.appendTo(installed)).isEmpty();
    final McpEndpoint secure = new McpEndpoint(URI.create("https://example.test/"), "Team-2");
    assertThat(secure.url()).isEqualTo("https://example.test/mcp/boards/Team-2");
  }

  @Test
  void preservesCommentsArraysTablesAndUnterminatedLines() {
    final String source = "\r\n  # Héllo  \r\nflags = [1, 2]\r\n[projects.'a.b']\r\n"
        + "trust_level = 'trusted'\r\n[mcp_servers.other]\r\ncommand = 'tool'   ";
    final String installed = config.appendTo(source).orElseThrow();
    assertThat(installed).startsWith(source + "\r\n\r\n[mcp_servers.canai]\r\n")
        .doesNotContainPattern("(?<!\\r)\\n");
    assertThat(config.appendTo(installed)).isEmpty();
    assertThat(config.appendTo("""
        [mcp_servers."canai"]
        enabled = true
        required = false
        bearer_token_env_var = 'CANAI_MCP_TOKEN'
        url = 'http://127.0.0.1:8081/mcp/boards/canai' # local
        """)).isEmpty();
  }

  @Test
  void blocksIncompatibleOrAmbiguousProjectsWithoutEchoingSecrets() {
    final String current = config.appendTo("").orElseThrow();
    for (final String conflict : List.of("[invalid", "mcp_servers = 1", "mcp_servers = {}",
        "[[mcp_servers]]", "[mcp_servers.canai]\ncommand = 'private-value'",
        current + current, current + "enabled = false", current + "http_headers = {}",
        current + "startup_timeout_sec = 'invalid'",
        current.replace("8081", "8082"), current.replace("CANAI_MCP_TOKEN", "OTHER"),
        current.replace("mcp_servers.canai", "mcp_servers.other"))) {
      assertThatThrownBy(() -> config.appendTo(conflict)).as(conflict)
          .isInstanceOf(McpConfigException.class).hasMessageNotContaining("private-value");
    }
  }

  @Test
  void rejectsUntrustedOrTransientAddresses() {
    for (final String origin : List.of("http://example.test", "https://user:pass@example.test",
        "http://localhost:0", "https://example.test/session", "https://example.test?q=token",
        "https://example.test#token", "file:///tmp", "https://host:70000")) {
      assertThatThrownBy(() -> new McpEndpoint(URI.create(origin), "team"))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> new McpEndpoint(BOARD.origin(), "../other"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}

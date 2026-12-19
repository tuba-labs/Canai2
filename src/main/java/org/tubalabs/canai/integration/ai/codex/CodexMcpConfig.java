package org.tubalabs.canai.integration.ai.codex;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;
import org.tubalabs.canai.integration.McpConfigException;
import org.tubalabs.canai.integration.ai.McpEndpoint;

/** Append one table without serializing or normalizing existing project settings. */
public record CodexMcpConfig(McpEndpoint endpoint) {
  private static final String SERVERS = "mcp_servers";
  private static final String SERVER = "canai";
  private static final Set<String> OPTIONS = Set.of("url", "bearer_token_env_var", "enabled",
      "required", "startup_timeout_sec", "tool_timeout_sec");

  public Optional<String> appendTo(String source) {
    final TomlTable before = parse(source);
    if (current(before)) {
      return Optional.empty();
    }
    final String newline = source.contains("\r\n") ? "\r\n" : "\n";
    final String separator = source.isEmpty() ? ""
        : (source.endsWith("\n") ? newline : newline + newline);
    final String candidate = source + separator + "[mcp_servers.canai]" + newline
        + "url = \"" + endpoint.url() + "\"" + newline
        + "bearer_token_env_var = \"" + McpEndpoint.TOKEN_ENV + "\"" + newline;
    final TomlTable after = parse(candidate);
    if (!current(after) || !preserved(before, after)) {
      throw new McpConfigException("Check the mcp_servers table before installing Canai.");
    }
    return Optional.of(candidate);
  }

  private static TomlTable parse(String text) {
    final TomlParseResult result = Toml.parse(text);
    if (result.hasErrors()) {
      throw new McpConfigException("Repair .codex/config.toml and check for duplicate or "
          + "inline mcp_servers tables.");
    }
    return result;
  }

  private boolean current(TomlTable config) {
    if (!config.contains(SERVERS)) {
      return false;
    }
    if (!(config.get(SERVERS) instanceof TomlTable servers)) {
      throw new McpConfigException("Use a separate [mcp_servers.name] table for each server.");
    }
    for (final Map.Entry<String, Object> entry : servers.entrySet()) {
      if (!(entry.getValue() instanceof TomlTable server)) {
        throw new McpConfigException("Check the server tables in .codex/config.toml.");
      }
      if (SERVER.equals(entry.getKey())) {
        if (!matches(server)) {
          throw new McpConfigException("Review [mcp_servers.canai] in .codex/config.toml. "
              + "Remove the conflict or enable it with the correct URL and token variable.");
        }
      } else if (SERVER.equalsIgnoreCase(entry.getKey())
          || endpoint.url().equals(server.get("url"))) {
        throw new McpConfigException("Consolidate Canai registrations under [mcp_servers.canai].");
      }
    }
    return servers.contains(SERVER);
  }

  private boolean matches(TomlTable server) {
    return endpoint.url().equals(server.get("url"))
        && McpEndpoint.TOKEN_ENV.equals(server.get("bearer_token_env_var"))
        && (!server.contains("enabled") || Boolean.TRUE.equals(server.get("enabled")))
        && (!server.contains("required") || server.isBoolean("required"))
        && validTimeout(server.get("startup_timeout_sec"))
        && validTimeout(server.get("tool_timeout_sec"))
        && OPTIONS.containsAll(server.keySet());
  }

  private static boolean validTimeout(Object value) {
    return value == null || value instanceof Number seconds
        && Double.isFinite(seconds.doubleValue()) && seconds.doubleValue() > 0;
  }

  private static boolean preserved(TomlTable before, TomlTable after) {
    for (final Map.Entry<String, Object> entry : before.entrySet()) {
      final Object value = after.get(List.of(entry.getKey()));
      if (entry.getKey().equals(SERVERS)) {
        if (!preserved((TomlTable) entry.getValue(), (TomlTable) value)) {
          return false;
        }
      } else if (!same(entry.getValue(), value)) {
        return false;
      }
    }
    return true;
  }

  private static boolean same(Object first, Object second) {
    if (first instanceof TomlTable table && second instanceof TomlTable other) {
      return Toml.equals(table, other);
    }
    if (first instanceof TomlArray array && second instanceof TomlArray other) {
      return Toml.equals(array, other);
    }
    return first.equals(second);
  }
}

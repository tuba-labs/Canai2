package org.tubalabs.canai.integration.ai.codex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.integration.ai.AgentException;

/** Codex read-only mode normally permits reads throughout the host filesystem. */
final class CodexTextOnly {
  private static final String INSTRUCTIONS = "Follow the requested text task. Use no tools. "
      + "Respond only with JSON matching the supplied schema.";

  private CodexTextOnly() {
  }

  static void prepare(Path directory, Path home) throws IOException {
    checkHome(home);
    Files.writeString(instructions(directory), INSTRUCTIONS, StandardOpenOption.CREATE_NEW);
  }

  static void checkHome(Path home) throws IOException {
    // --ignore-user-config still loads global AGENTS instructions from the login profile.
    for (final String name : List.of("AGENTS.override.md", "AGENTS.md")) {
      final Path file = home.resolve(name);
      if (!Files.notExists(file) && Files.size(file) > 0) {
        throw new AgentException("Cannot isolate this turn from global instructions.");
      }
    }
  }

  static List<String> options(Path directory) {
    // Embedded double quotes interfere with Windows command-line quoting for paths with spaces.
    final String file = instructions(directory).toString();
    final List<String> options = new ArrayList<>(List.of("--ephemeral", "--ignore-user-config",
        "--ignore-rules", "-c", "model_instructions_file='''" + file + "'''",
        "-c", "permissions.classify.filesystem={':workspace_roots'='read'}",
        "-c", "default_permissions='classify'", "-c", "approval_policy='never'",
        "-c", "skills.include_instructions=false", "-c", "project_doc_max_bytes=0",
        "-c", "web_search='disabled'", "-c", "mcp_servers={}", "-c", "agents.max_threads=1"));
    for (final String feature : List.of("shell_tool", "unified_exec", "view_image",
        "multi_agent", "apps", "plugins", "memories", "hooks", "image_generation",
        "browser_use", "computer_use", "code_mode")) {
      options.addAll(List.of("--disable", feature));
    }
    return options;
  }

  private static Path instructions(Path directory) {
    return directory.toAbsolutePath().resolve("instructions.md");
  }
}

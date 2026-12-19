package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;
import static org.tubalabs.canai.integration.git.LocalGitCommand.withIndex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.McpConfigException;

/** Keep the exact verified commit reachable across a push with unknown outcome. */
record McpCommit(Path checkout, String branch) {
  private String ref() {
    return "refs/canai/mcp/" + branch;
  }

  Optional<String> checkpoint() {
    final LocalGitCommand.Result result = run(checkout, "rev-parse", "--verify", "--quiet", ref());
    if (result.exit() == 1) {
      return Optional.empty();
    }
    return Optional.of(result.require("Read MCP checkpoint"));
  }

  void checkRecovery(Optional<String> pending, String head, Optional<String> edit) {
    if (pending.isEmpty()) {
      return;
    }
    final String candidate = pending.orElseThrow();
    if (edit.isEmpty() && run(checkout, "merge-base", "--is-ancestor", candidate, head).ok()) {
      return;
    }
    if (edit.isPresent() && new McpConfigTree(checkout).matches(head, candidate,
        edit.orElseThrow())) {
      return;
    }
    throw new McpConfigException("Testing or configuration changed. Review the saved commit at "
        + ref() + " and move that local ref aside after resolving the divergence.");
  }

  String prepare(String parent, String content, Optional<String> pending) {
    if (pending.isPresent()) {
      return pending.orElseThrow();
    }
    final String candidate = create(parent, content);
    if (!new McpConfigTree(checkout).matches(parent, candidate, content)) {
      throw new McpConfigException("Could not verify the MCP commit. Check the source checkout.");
    }
    run(checkout, "update-ref", "--no-deref", ref(), candidate, "0".repeat(parent.length()))
        .require("Record MCP checkpoint");
    return candidate;
  }

  void clear(String commit) {
    run(checkout, "update-ref", "--no-deref", "-d", ref(), commit)
        .require("Complete MCP publication");
  }

  private String create(String parent, String content) {
    try {
      final Path temp = Files.createTempDirectory("canai-mcp-");
      final Path file = temp.resolve("config.toml");
      final Path index = temp.resolve("index");
      try {
        Files.writeString(file, content);
        final String blob = run(checkout, "hash-object", "-w", "--no-filters", file.toString())
            .require("Write MCP configuration");
        withIndex(checkout, index, "read-tree", parent).require("Read testing tree");
        withIndex(checkout, index, "update-index", "--add", "--cacheinfo", "100644", blob,
            McpConfigTree.FILE).require("Stage MCP configuration");
        final String tree = withIndex(checkout, index, "write-tree").require("Write MCP tree");
        return run(checkout, "-c", "user.name=Canai", "-c", "user.email=canai@localhost",
            "commit-tree", tree, "-p", parent, "-m", "Configure Canai MCP for Codex")
            .require("Commit MCP configuration");
      } finally {
        Files.deleteIfExists(file);
        Files.deleteIfExists(index);
        Files.deleteIfExists(temp.resolve("index.lock"));
        Files.deleteIfExists(temp);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Cannot prepare the isolated MCP index.", e);
    }
  }
}

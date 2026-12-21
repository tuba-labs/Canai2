package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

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
    final String candidate = new SingleFileCommit(checkout, parent)
        .create(McpConfigTree.FILE, "100644", content, "Configure Canai MCP for Codex");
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
}

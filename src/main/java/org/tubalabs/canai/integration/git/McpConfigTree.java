package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.charset.CharacterCodingException;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.McpConfigException;

/** Inspect both path components in the Git tree, independent of the local filesystem. */
record McpConfigTree(Path checkout) {
  static final String FILE = ".codex/config.toml";

  String read(String commit) {
    try {
      return entry(commit, ".codex", "040000 tree ")
          .flatMap(tree -> entry(tree, "config.toml", "100644 blob "))
          .map(blob -> exact(checkout, "cat-file", "blob", blob)).orElse("");
    } catch (final GitCheckoutException e) {
      if (e.getCause() instanceof CharacterCodingException) {
        throw new McpConfigException("Check the project paths and save " + FILE + " as UTF-8.", e);
      }
      throw e;
    }
  }

  private Optional<String> entry(String tree, String name, String prefix) {
    Optional<String> found = Optional.empty();
    for (final String line : exact(checkout, "ls-tree", "-z", tree).split("\0")) {
      if (line.isEmpty()) {
        continue;
      }
      final String[] parts = line.split("\t", 2);
      if (name.equalsIgnoreCase(parts[1].replaceFirst("[ .]+$", ""))) {
        if (!name.equals(parts[1]) || !parts[0].startsWith(prefix) || found.isPresent()) {
          throw new McpConfigException("Use a regular " + FILE
              + " file. Remove links, executable modes and conflicting path names.");
        }
        found = Optional.of(parts[0].substring(prefix.length()));
      }
    }
    return found;
  }

  boolean matches(String parent, String commit, String content) {
    return MergeRefs.validCommit(commit)
        && parent.equals(run(checkout, "show", "-s", "--format=%P", commit)
            .require("Check MCP commit parent"))
        && (FILE + "\0").equals(exact(checkout, "diff-tree", "-r", "--no-renames",
            "--ignore-submodules=none", "--name-only", "--no-commit-id", "-z", parent, commit,
            "--"))
        && content.equals(read(commit));
  }
}

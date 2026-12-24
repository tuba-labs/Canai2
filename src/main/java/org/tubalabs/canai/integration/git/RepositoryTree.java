package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class RepositoryTree {
  public String head(Path checkout) {
    return exact(checkout, "rev-parse", "--verify", "HEAD^{commit}").strip();
  }

  public List<String> files(Path source, String revision) {
    requireCommit(revision);
    return fields(exact(source, "ls-tree", "-rz", "--name-only", revision));
  }

  public List<Change> changes(Path source, Path checkout, String baseline, String target) {
    requireCommit(baseline);
    requireCommit(target);
    if (baseline.equals(target)) {
      return List.of();
    }
    final ProcessBuilder diff = LocalGitCommand.git("diff", "--no-ext-diff", "--no-textconv",
        "--name-status", "-z", "-M", baseline, target, "--");
    if (!source.equals(checkout)) {
      final String objects = exact(source, "rev-parse", "--path-format=absolute", "--git-path",
          "objects").strip();
      if (objects.contains(File.pathSeparator)) {
        throw new GitCheckoutException("Invalid object directory.");
      }
      diff.environment().put("GIT_ALTERNATE_OBJECT_DIRECTORIES", objects);
    }
    return parse(LocalGitCommand.run(checkout, diff, Optional.empty(), true)
        .require("Compare repository revisions"));
  }

  static List<Change> parse(String output) {
    final Iterator<String> parts = fields(output).iterator();
    final List<Change> changes = new ArrayList<>();
    while (parts.hasNext()) {
      final String status = parts.next();
      final String file = parts.next();
      changes.add(new Change(status, file, status.startsWith("R") ? parts.next() : ""));
    }
    return changes;
  }

  private static List<String> fields(String output) {
    return output.isEmpty() ? List.of() : List.of(output.split("\0"));
  }

  private static void requireCommit(String revision) {
    if (!MergeRefs.validCommit(revision)) {
      throw new GitCheckoutException("Expected a pinned revision.");
    }
  }

  public record Change(String status, String file, String renamedTo) {
  }
}

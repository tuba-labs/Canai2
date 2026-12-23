package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/** Ignored local settings and credentials can be unique even when Git reports a clean tree. */
final class BuildOutput {
  private static final Set<String> DIRECTORIES = Set.of("target", "build", "out", "dist", "obj",
      ".gradle", ".kotlin", "node_modules", ".next", "__pycache__", "coverage");

  private BuildOutput() {
  }

  static boolean onlyIgnoredOutput(Path checkout) {
    final String ignored = LocalGitCommand.exact(checkout, "ls-files", "--others", "--ignored",
        "--exclude-standard", "--directory", "-z");
    return ignored.isEmpty() || Arrays.stream(ignored.split("\0")).allMatch(BuildOutput::output);
  }

  private static boolean output(String path) {
    final int last = path.lastIndexOf('/');
    return last >= 0 && Arrays.stream(path.substring(0, last).split("/"))
        .anyMatch(DIRECTORIES::contains);
  }
}

package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.tubalabs.canai.integration.McpConfigException;

public interface GitMcpInstallation {
  Result inspect(Target target);

  Result install(Target target, String expected, Supplier<GitRemote> publication);

  record Target(Path checkout, GitRemote remote, String branch,
                Function<String, Optional<String>> edit) {
    public Target {
      if (!GitRefNames.validBranch(branch) || "canai-board".equalsIgnoreCase(branch)
          || branch.toLowerCase(Locale.ROOT).startsWith("canai/")) {
        throw new McpConfigException("Choose a source testing branch and save settings.");
      }
    }
  }

  enum State {
    MISSING, CURRENT, ATTENTION
  }

  record Result(String revision, State state, String message) {
    public static Result attention(String revision, String message) {
      return new Result(revision, State.ATTENTION, message);
    }
  }
}

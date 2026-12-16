package org.tubalabs.canai.integration.git;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

final class LocalGitCommand {
  private LocalGitCommand() {
  }

  static Result run(Path directory, String... arguments) {
    final String disabledHooks = File.separatorChar == '\\' ? "NUL" : "/dev/null";
    final List<String> command = new ArrayList<>(List.of("git", "-c",
        "core.hooksPath=" + disabledHooks));
    command.addAll(List.of(arguments));
    return run(directory, new ProcessBuilder(command));
  }

  static Result run(Path directory, ProcessBuilder command) {
    try {
      final Path output = Files.createTempFile("canai-local-git-", ".log");
      try {
        final ProcessBuilder builder = command.directory(directory.toFile())
            .redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().put("GIT_TERMINAL_PROMPT", "0");
        builder.environment().put("GIT_NO_REPLACE_OBJECTS", "1");
        builder.environment().remove("GIT_DIR");
        builder.environment().remove("GIT_WORK_TREE");
        builder.environment().remove("GIT_INDEX_FILE");
        final Process process = builder.start();
        try {
          if (!process.waitFor(30, TimeUnit.SECONDS)) {
            throw new GitCheckoutException("The local Git command timed out.");
          }
          return new Result(process.exitValue(), Files.readString(output, StandardCharsets.UTF_8)
              .strip());
        } finally {
          if (process.isAlive()) {
            process.destroyForcibly();
          }
        }
      } finally {
        Files.deleteIfExists(output);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not run local Git.", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Local Git was interrupted.", e);
    }
  }

  record Result(int exit, String output) {
    boolean ok() {
      return exit == 0;
    }

    String require(String action) {
      if (!ok()) {
        throw new GitCheckoutException(action + " failed. " + output);
      }
      return output;
    }
  }
}

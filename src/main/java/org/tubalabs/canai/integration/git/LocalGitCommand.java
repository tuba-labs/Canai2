package org.tubalabs.canai.integration.git;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.tubalabs.canai.tools.ProgressReporter;

final class LocalGitCommand {
  private LocalGitCommand() {
  }

  static Result run(Path directory, String... arguments) {
    return run(directory, git(arguments));
  }

  static void transfer(Path directory, String operation, String... arguments) {
    final ProcessBuilder command = git(operation, "--progress");
    command.command().addAll(List.of(arguments));
    GitTransfer.WORKSPACE.run(prepare(directory, command), ProgressReporter.NONE);
  }

  static Result withIndex(Path directory, Path index, String... arguments) {
    return run(directory, git(arguments), Optional.of(index), false);
  }

  /** Older isolated workspaces may never have fetched the verified testing revision. */
  static Result commonAncestor(Path board, Path directory, String tip, String verified) {
    final ProcessBuilder command = git("merge-base", "--all", tip, verified);
    if (!board.equals(directory)) {
      final String objects = run(board, "rev-parse", "--path-format=absolute", "--git-path",
          "objects").require("Locate testing objects");
      if (objects.contains(File.pathSeparator)) {
        throw new GitCheckoutException("Cannot resolve the testing object directory.");
      }
      command.environment().put("GIT_ALTERNATE_OBJECT_DIRECTORIES", objects);
    }
    return run(directory, command);
  }

  static String exact(Path directory, String... arguments) {
    return run(directory, git(arguments), Optional.empty(), true).require("Read Git object");
  }

  static ProcessBuilder git(String... arguments) {
    final String disabledHooks = File.separatorChar == '\\' ? "NUL" : "/dev/null";
    final List<String> command = new ArrayList<>(List.of("git", "-c",
        "core.hooksPath=" + disabledHooks));
    command.addAll(List.of(arguments));
    return new ProcessBuilder(command);
  }

  static Result run(Path directory, ProcessBuilder command) {
    return run(directory, command, Optional.empty(), false);
  }

  static ProcessBuilder prepare(Path directory, ProcessBuilder command) {
    command.environment().put("GIT_TERMINAL_PROMPT", "0");
    command.environment().put("GIT_NO_REPLACE_OBJECTS", "1");
    command.environment().remove("GIT_DIR");
    command.environment().remove("GIT_WORK_TREE");
    command.environment().remove("GIT_INDEX_FILE");
    return command.directory(directory.toFile());
  }

  private static Result run(Path directory, ProcessBuilder command, Optional<Path> index,
      boolean exact) {
    try {
      final Path output = Files.createTempFile("canai-local-git-", ".log");
      try (final CommandLog ignored = new CommandLog(output)) {
        final ProcessBuilder builder = prepare(directory, command)
            .redirectErrorStream(!exact).redirectOutput(output.toFile());
        if (exact) {
          builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        }
        index.ifPresent(path -> builder.environment().put("GIT_INDEX_FILE", path.toString()));
        final Process process = builder.start();
        try (final GitProcess tree = new GitProcess(process)) {
          if (!process.waitFor(30, TimeUnit.SECONDS)) {
            throw GitFailure.GIT_TIMEOUT.failure();
          }
          final String text = Files.readString(output, StandardCharsets.UTF_8);
          return new Result(process.exitValue(), exact ? text : text.strip());
        }
      }
    } catch (final IOException e) {
      throw GitFailure.LOCAL_GIT_FAILED.causedBy(e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Local Git was interrupted.", e);
    }
  }

  private record CommandLog(Path path) implements AutoCloseable {
    @Override
    public void close() throws IOException {
      Files.deleteIfExists(path);
    }
  }

  record Result(int exit, String output) {
    boolean ok() {
      return exit == 0;
    }

    /** Use a fixed operation label. Only the label and status may enter diagnostics. */
    String require(String action) {
      if (!ok()) {
        throw new GitCommandException(action, exit);
      }
      return output;
    }
  }
}

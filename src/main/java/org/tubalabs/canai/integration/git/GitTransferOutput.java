package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.OptionalInt;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.tubalabs.canai.tools.ProgressReporter;

/** Keep only known stage names and numbers. Git diagnostics can contain credentials and paths. */
final class GitTransferOutput {
  private static final Pattern PROGRESS = Pattern.compile(
      "^(?:remote: )?(Counting objects|Compressing objects|Receiving objects|Resolving deltas"
          + "|Updating files|Filtering content|Checking out files):\\s*(100|[0-9]{1,2})%"
          + " \\([0-9]+/[0-9]+\\)(?:, ([0-9]{1,12}(?:\\.[0-9]{1,2})? (?:[KMGT]iB|bytes)))?");
  private final String subject;
  private final ProgressReporter reporter;
  private final LongSupplier nanoTime;
  private volatile long lastOutput;
  private String advice = "Check the clone URL and the server account's repository access.";

  GitTransferOutput(String subject, ProgressReporter reporter) {
    this(subject, reporter, System::nanoTime);
  }

  GitTransferOutput(String subject, ProgressReporter reporter, LongSupplier nanoTime) {
    this.subject = subject;
    this.reporter = reporter;
    this.nanoTime = nanoTime;
    lastOutput = nanoTime.getAsLong();
  }

  long silentNanos() {
    return nanoTime.getAsLong() - lastOutput;
  }

  String advice() {
    return advice;
  }

  void read(InputStream stream) {
    try (final InputStreamReader input = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
      final char[] buffer = new char[4096];
      final StringBuilder line = new StringBuilder();
      int count;
      while ((count = input.read(buffer)) != -1) {
        lastOutput = nanoTime.getAsLong();
        for (int i = 0; i < count; i++) {
          if (buffer[i] == '\r' || buffer[i] == '\n') {
            accept(line.toString());
            line.setLength(0);
          } else if (line.length() < 512) {
            line.append(buffer[i]);
          }
        }
      }
      accept(line.toString());
    } catch (final IOException ignored) {
      // The process can close stderr on termination. Its exit status decides success.
    }
  }

  private void accept(String line) {
    if (line.isEmpty()) {
      return;
    }
    final Matcher match = PROGRESS.matcher(line);
    if (match.find()) {
      final int percent = Integer.parseInt(match.group(2));
      final String received = match.group(3) == null ? "" : " · " + match.group(3);
      reporter.update(OptionalInt.of(percent), match.group(1) + " · " + subject + received);
    } else if (line.contains("No space left on device")) {
      advice = "Free up space on the Canai server and try again.";
    } else {
      GitRemoteProblem.recognize(line).ifPresent(problem -> advice = switch (problem) {
        case ACCESS, AUTHENTICATION -> "Check the server account's read access to the repository.";
        case TRANSPORT -> problem.advice();
        default -> advice;
      });
    }
  }
}

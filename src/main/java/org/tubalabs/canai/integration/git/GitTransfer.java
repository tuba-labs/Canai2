package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.tools.ProgressReporter;

/** A large checkout can take much longer than a remote branch lookup. */
@RequiredArgsConstructor
enum GitTransfer {
  CLONE("source repository", "Could not download the source repository."),
  BOARD("board history", "Could not prepare the board history.");

  private static final Duration IDLE = Duration.ofMinutes(3);
  private final String subject;
  private final String failure;

  void run(ProcessBuilder command, ProgressReporter reporter) {
    command.environment().put("LC_ALL", "C");
    command.redirectError(ProcessBuilder.Redirect.PIPE);
    command.redirectOutput(ProcessBuilder.Redirect.DISCARD);
    try {
      final Process process = command.start();
      try {
        process.getOutputStream().close();
        await(process, new GitTransferOutput(subject, reporter));
      } finally {
        GitCli.stop(process);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not start or communicate with Git.", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Git connection was interrupted.", e);
    }
  }

  void await(Process process, GitTransferOutput output) throws InterruptedException {
    final Thread reader = Thread.startVirtualThread(() -> output.read(process.getErrorStream()));
    while (process.isAlive()) {
      final long remaining = IDLE.toNanos() - output.silentNanos();
      if (remaining <= 0) {
        throw new GitCheckoutException("Git stopped reporting progress on the " + subject
            + " for " + IDLE.toMinutes() + " minutes. Check the connection and try again.");
      }
      process.waitFor(remaining, TimeUnit.NANOSECONDS);
    }
    // A helper process can keep stderr open after Git has already exited.
    reader.join(Duration.ofSeconds(5));
    if (process.exitValue() != 0) {
      throw new GitCheckoutException(failure + " " + output.advice());
    }
  }
}

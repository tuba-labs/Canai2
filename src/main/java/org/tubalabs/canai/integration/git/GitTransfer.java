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
  BOARD("board history", "Could not prepare the board history."),
  WORKSPACE("local checkout", "Could not transfer the local checkout.");

  private static final Duration IDLE = Duration.ofMinutes(3);
  private final String subject;
  private final String failure;

  void run(ProcessBuilder command, ProgressReporter reporter) {
    run(command, reporter, IDLE);
  }

  void run(ProcessBuilder command, ProgressReporter reporter, Duration idle) {
    command.environment().put("LC_ALL", "C");
    command.redirectError(ProcessBuilder.Redirect.PIPE);
    command.redirectOutput(ProcessBuilder.Redirect.DISCARD);
    try {
      final Process process = command.start();
      try (final GitProcess tree = new GitProcess(process)) {
        process.getOutputStream().close();
        await(process, new GitTransferOutput(subject, reporter), tree, idle);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not start or communicate with Git.", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GitCheckoutException("Git connection was interrupted.", e);
    }
  }

  void await(Process process, GitTransferOutput output) throws InterruptedException {
    await(process, output, new GitProcess(process), IDLE);
  }

  private void await(Process process, GitTransferOutput output, GitProcess tree, Duration idle)
      throws InterruptedException {
    final Thread reader = Thread.startVirtualThread(() -> output.read(process.getErrorStream()));
    while (process.isAlive()) {
      final long remaining = idle.toNanos() - output.silentNanos();
      if (remaining <= 0) {
        if (this == WORKSPACE) {
          throw GitFailure.TRANSFER_STALLED.failure();
        }
        throw new GitCheckoutException("Git stopped reporting progress on the " + subject
            + " for " + idle.toMinutes() + " minutes. Check the connection and try again.");
      }
      if (this == WORKSPACE) {
        tree.observe();
        process.waitFor(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(500)),
            TimeUnit.NANOSECONDS);
      } else {
        process.waitFor(remaining, TimeUnit.NANOSECONDS);
      }
    }
    // A helper process can keep stderr open after Git has already exited.
    reader.join(Duration.ofSeconds(5));
    if (process.exitValue() != 0) {
      throw new GitCheckoutException(this == WORKSPACE ? failure : failure + " " + output.advice());
    }
  }
}

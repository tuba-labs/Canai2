package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
@Timeout(60)
class WorkspaceTransferIT {
  @Test
  void readsProgressThroughTheFinalUpdateOfARealChild() {
    final List<Integer> updates = new ArrayList<>();
    GitTransfer.WORKSPACE.run(command("progress"),
        (percent, message) -> updates.add(percent.orElseThrow()));
    assertThat(updates).containsExactly(0, 50, 100);
  }

  @Test
  void stallStopsBothProcessesBeforeReturning(@TempDir Path root) throws IOException {
    final Path ids = root.resolve("pids");
    assertThatThrownBy(() -> GitTransfer.WORKSPACE.run(command(ids.toString()),
        ProgressReporter.NONE, Duration.ofSeconds(3))).isInstanceOf(GitOperationException.class)
        .hasMessageContaining("timed out");
    assertThat(Files.readAllLines(ids)).hasSize(2).allSatisfy(id ->
        assertThat(ProcessHandle.of(Long.parseLong(id)).filter(ProcessHandle::isAlive)).isEmpty());
  }

  private static ProcessBuilder command(String mode) {
    return new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(), "-cp",
        System.getProperty("java.class.path"), WorkspaceTransferIT.class.getName(), mode);
  }

  public static void main(String[] args) throws Exception {
    if (args[0].equals("progress")) {
      for (int tick = 0; tick <= 100; tick += 50) {
        System.err.println("Receiving objects: " + tick + "% (" + tick + "/100)");
      }
    } else if (args[0].equals("helper")) {
      // Watchdog only. The three-second stall check must kill this process and its parent.
      Thread.sleep(10_000);
    } else {
      final Process helper = command("helper").inheritIO().start();
      Files.writeString(Path.of(args[0]), ProcessHandle.current().pid() + "\n" + helper.pid());
      helper.waitFor();
    }
  }
}

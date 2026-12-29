package org.tubalabs.canai.integration.ai.codex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Disposable JVMs only. Deliberately retain stdio across two generations. */
final class JobFixture {
  private JobFixture() {
  }

  static void run(String mode, Path directory) throws IOException, InterruptedException {
    if (mode.equals("job-child")) {
      waitFor(directory.resolve("stop"));
      return;
    }
    if (mode.equals("job-middle")) {
      final Process orphan = FixtureCodex.command("job-child", directory).inheritIO().start();
      Files.writeString(directory.resolve("orphan"), Long.toString(orphan.pid()));
      return;
    }
    if (mode.equals("job-grace")) {
      final ProcessHandle root = ProcessHandle.current().parent().orElseThrow();
      Files.createFile(directory.resolve("listening"));
      root.onExit().orTimeout(15, TimeUnit.SECONDS).join();
      Files.createFile(directory.resolve("finished"));
      return;
    }
    final boolean server = mode.equals("job-server") || mode.equals("job-fallback");
    final Path group = Files.createDirectory(directory.resolve(server ? "server" : "exec"));
    final Process middle = FixtureCodex.command("job-middle", group).inheritIO().start();
    if (middle.waitFor() != 0) {
      throw new IOException("Failed to start grandchild");
    }
    if (mode.equals("job-clean")) {
      FixtureCodex.command("job-grace", group).inheritIO().start();
      waitFor(group.resolve("listening"));
    }
    Files.writeString(group.resolve("middle"), Long.toString(middle.pid()));
    Files.writeString(group.resolve("ready"), Long.toString(ProcessHandle.current().pid()));
    if (server) {
      new FixtureServer(directory).run(mode.equals("job-server") ? "server" : "server-old");
    } else if (mode.equals("job-crash")) {
      Runtime.getRuntime().halt(23);
    } else {
      if (mode.equals("job-hold")) {
        waitFor(directory.resolve("release"));
      }
      Files.writeString(directory.resolve("response.txt"), "done");
    }
  }

  private static void waitFor(Path file) throws IOException, InterruptedException {
    final long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    while (!Files.exists(file)) {
      if (System.nanoTime() > deadline) {
        throw new IOException("Fixture signal missing");
      }
      Thread.sleep(10);
    }
  }
}

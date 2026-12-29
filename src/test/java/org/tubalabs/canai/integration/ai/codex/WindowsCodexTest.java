package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.codex.windows.WindowsProcess;

@Tag("automated-integration")
@EnabledOnOs(OS.WINDOWS)
class WindowsCodexTest {
  private static final Duration LIMIT = Duration.ofSeconds(15);
  @TempDir
  Path root;

  @ParameterizedTest
  @ValueSource(strings = {"job-server", "job-fallback", "job-clean", "job-crash"})
  void closesOrphansEvenWhenTheyInheritStdout(String mode) throws Exception {
    final Path directory = root.resolve("with spaces é");
    final boolean server = mode.equals("job-server") || mode.equals("job-fallback");
    final HarnessRequest request = request(directory).toBuilder()
        .responseText(server ? Optional.of((id, text) -> {}) : Optional.empty()).build();
    final HarnessRun run = OfflineCodex.fixture(directory, mode).start(request);
    try {
      if (mode.equals("job-crash")) {
        assertThatThrownBy(() -> HarnessRun.await(run, LIMIT)).hasRootCauseMessage(
            "Codex exited with code 23. See " + directory.resolve("stderr.log"));
      } else {
        assertThat(HarnessRun.await(run, LIMIT).response())
            .contains(mode.equals("job-server") ? "final" : "done");
      }
      if (server) {
        assertThat(OfflineCodex.alive(directory.resolve("server/orphan"))).isFalse();
      }
      if (!mode.equals("job-server")) {
        assertThat(OfflineCodex.alive(directory.resolve("exec/orphan"))).isFalse();
      }
      if (mode.equals("job-clean")) {
        assertThat(directory.resolve("exec/finished")).exists();
      }
    } finally {
      run.cancel();
    }
  }

  @Test
  void isolatesConcurrentJobsAndIndependentCopiesOfTheSameExecutable() throws Exception {
    final Path first = root.resolve("first");
    final Path second = root.resolve("second");
    final Process independent = FixtureCodex.command("child", root).start();
    final HarnessRun one = OfflineCodex.fixture(first, "job-hold").start(request(first));
    final HarnessRun two = OfflineCodex.fixture(second, "job-hold").start(request(second));
    try {
      final ProcessHandle a = OfflineCodex.orphan(first);
      final ProcessHandle b = OfflineCodex.orphan(second);
      assertThat(a.isAlive()).isTrue();
      Files.createFile(first.resolve("release"));
      HarnessRun.await(one, LIMIT);
      assertThat(a.isAlive()).isFalse();
      assertThat(two.process().orElseThrow().isAlive()).isTrue();
      assertThat(b.isAlive()).isTrue();
      assertThat(independent.isAlive()).isTrue();
      two.cancel();
      two.completion().toCompletableFuture().handle((result, error) -> null)
          .get(10, TimeUnit.SECONDS);
      assertThat(b.isAlive()).isFalse();
      assertThat(independent.isAlive()).isTrue();
    } finally {
      one.cancel();
      two.cancel();
      independent.destroyForcibly().waitFor();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void yoloSelectionOnlyKeepsChildrenOnSuccess(boolean cancel) throws Exception {
    final Path directory = root.resolve("yolo");
    final HarnessRequest request = request(directory).toBuilder().access(Access.YOLO)
        .leaveWorkOpen(true).build();
    final HarnessRun run = OfflineCodex.fixture(directory, "job-hold").start(request);
    final ProcessHandle orphan = OfflineCodex.orphan(directory);
    try {
      if (cancel) {
        run.cancel();
        assertThatThrownBy(() -> HarnessRun.await(run, LIMIT)).isInstanceOf(AgentException.class);
      } else {
        Files.createFile(directory.resolve("release"));
        assertThat(HarnessRun.await(run, LIMIT).response()).isEqualTo("done");
      }
      assertThat(orphan.isAlive()).isEqualTo(!cancel);
    } finally {
      run.cancel();
      if (orphan.isAlive()) {
        final CompletableFuture<ProcessHandle> stopped = orphan.onExit();
        Files.createFile(directory.resolve("exec/stop"));
        stopped.get(5, TimeUnit.SECONDS);
      }
    }
  }

  @Test
  void losingTheOwningJvmClosesTheJob() throws Exception {
    final String classpath = Stream.of(WindowsProcess.class, FixtureCodex.class, Native.class,
        Kernel32.class, LoggerFactory.class)
        .map(type -> type.getProtectionDomain().getCodeSource().getLocation().toExternalForm())
        .map(url -> Path.of(URI.create(url)).toString())
        .collect(Collectors.joining(File.pathSeparator));
    final Process owner = new ProcessBuilder(FixtureCodex.javaExecutable().toString(),
        "-cp", classpath, Owner.class.getName(), root.toString())
        .redirectError(ProcessBuilder.Redirect.INHERIT).start();
    try {
      final ProcessHandle orphan = OfflineCodex.orphan(root);
      final Path child = root.resolve("exec/ready");
      assertThat(OfflineCodex.alive(child)).isTrue();
      assertThat(orphan.isAlive()).isTrue();
      owner.destroyForcibly().waitFor();
      await().until(() -> !orphan.isAlive() && !OfflineCodex.alive(child));
    } finally {
      owner.destroyForcibly().waitFor();
    }
  }

  public static class Owner {
    public static void main(String[] args) throws Exception {
      WindowsProcess.start(FixtureCodex.command("job-hold", Path.of(args[0]))
          .redirectError(ProcessBuilder.Redirect.DISCARD), false).waitFor();
    }
  }

  @AfterEach
  void releasesWorkingDirectory() {
    // Windows can briefly retain the current directory lock after a process signals exit.
    await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(25))
        .ignoreException(IOException.class).until(() -> {
          Files.deleteIfExists(root.resolve("cwd"));
          return true;
        });
  }

  private HarnessRequest request(Path directory) throws IOException {
    return new HarnessRequest(new EngineChoice("codex", null, null), "offline",
        Files.createDirectories(root.resolve("cwd")), directory);
  }
}

package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;

public final class OfflineCodex {
  private OfflineCodex() {
  }

  public static Harness fixture(Path directory, String mode) {
    final CodexCli cli = mock(CodexCli.class);
    when(cli.available()).thenReturn(true);
    when(cli.appServer()).thenReturn(FixtureCodex.command(mode, directory));
    when(cli.process(any(), any(), anyList())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      return FixtureCodex.command(mode.equals("job-fallback") ? "job-exec" : mode,
          request.runDirectory()).directory(request.workspace().toFile());
    });
    return new CodexHarness(cli, new ObjectMapper(), mock(CodexModelCatalog.class));
  }

  public static ProcessHandle orphan(Path directory) throws Exception {
    final Path group = directory.resolve("exec");
    await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(20))
        .until(() -> Files.exists(group.resolve("ready")));
    assertThat(alive(group.resolve("middle"))).isFalse();
    return ProcessHandle.of(pid(group.resolve("orphan"))).orElseThrow();
  }

  static boolean alive(Path path) throws Exception {
    return ProcessHandle.of(pid(path)).filter(ProcessHandle::isAlive).isPresent();
  }

  private static long pid(Path path) throws Exception {
    return Long.parseLong(Files.readString(path));
  }
}

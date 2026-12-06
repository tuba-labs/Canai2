package org.tubalabs.canai.board.hooks;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@Tag("manual-integration")
@EnabledOnOs(OS.WINDOWS)
class HookCommandIT {
  @TempDir
  Path directory;

  @Test
  void executesWindowsBatchWithASpacedArgumentAndPreservesItsExitCode() throws Exception {
    final Path script = directory.resolve("stage hook.bat");
    Files.writeString(script, "@echo off\r\necho %~1\r\nexit /b 7\r\n");
    final HookCommand command = new HookCommand("\"" + script + "\" ${ticket.title}");
    final Process process = command.process(Map.of("ticket.title", "Ticket title"))
        .redirectErrorStream(true).start();
    try {
      assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
      assertThat(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8))
          .contains("Ticket title");
      assertThat(process.exitValue()).isEqualTo(7);
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly();
      }
    }
  }
}

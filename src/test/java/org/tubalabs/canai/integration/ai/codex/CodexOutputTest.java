package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

class CodexOutputTest {
  @Test
  void keepsTheExactLogAndRecoversAfterLargeOrMalformedEvents(@TempDir Path root)
      throws IOException {
    final CodexTiming timing = new CodexTiming();
    final CodexOutput output = new CodexOutput(new ObjectMapper(), timing,
        new CodexProgress(update -> {}));
    final Path file = Files.createFile(root.resolve("stdout.jsonl"));
    final String command = """
        {"type":"item.started","item":{"id":"a","type":"command_execution","command":"pytest"}}""";
    final String other = command.replace("pytest", "git diff").replace("\"a\"", "\"b\"");
    final byte[] log = (command + " {}\r\n" + "x".repeat(4200000)
        + "\nmalformed\n" + " ".repeat(16000) + other).getBytes(UTF_8);
    output.capture(new ByteArrayInputStream(log), file);
    assertThat(Files.readAllBytes(file)).isEqualTo(log);
    final long end = timing.elapsedMs() + 10;
    assertThat(timing.snapshot(end).testMs()).isZero();
    assertThat(timing.snapshot(end).commandMs()).isPositive();
  }
}

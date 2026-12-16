package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodexProgressTest {
  private final ObjectMapper json = new ObjectMapper();

  @Test
  void readsOnlyCompleteProgressEventsAndSkipsLongCommandOutput(@TempDir Path dir)
      throws IOException {
    final Path file = dir.resolve("stdout.jsonl");
    final CodexProgress reader = new CodexProgress(file, json);
    assertThat(reader.read()).isEmpty();
    final String event = message("{\"progress\":55}");
    Files.writeString(file, "x".repeat(20000) + "\n" + event.substring(0, 32));
    assertThat(reader.read()).isEmpty();
    Files.writeString(file, event.substring(32), StandardOpenOption.APPEND);
    assertThat(reader.read()).isEmpty();
    Files.writeString(file, "\r\n", StandardOpenOption.APPEND);
    assertThat(reader.read()).hasValue(55);
    assertThat(reader.read()).hasValue(55);
    Files.writeString(file, message("{\"progress\":80}") + "\n", StandardOpenOption.APPEND);
    assertThat(reader.read()).hasValue(80);
  }

  @Test
  void ignoresOtherItemsProseMalformedPercentagesAndFinalReplies(@TempDir Path dir)
      throws IOException {
    final String valid = message("{\"progress\":55}");
    final Path file = dir.resolve("stdout.jsonl");
    Files.write(file, List.of("broken", valid.replace("agent_message", "command_execution"),
        valid.replace("item.completed", "item.started"), message("55%"),
        message("{\"progress\":\"55\"}"), message("{\"progress\":55.0}"),
        message("{\"progress\":-1}"), message("{\"progress\":100}"),
        message("{\"progress\":55,\"extra\":0}"), message("{\"progress\":1,\"progress\":55}"),
        message("{\"progress\":55} {}"), message("{\"outcome\":\"failed\",\"progress\":55}")));
    assertThat(new CodexProgress(file, json).read()).isEmpty();
  }

  private String message(String text) throws IOException {
    return """
        {"type":"item.completed","item":{"type":"agent_message","text":%s}}"""
        .formatted(json.writeValueAsString(text));
  }
}

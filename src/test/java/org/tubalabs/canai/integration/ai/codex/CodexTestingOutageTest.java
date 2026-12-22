package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CodexTestingOutageTest {
  private static final String OUTAGE = """
      {"type":"item.completed","item":{"type":"mcp_tool_call","server":"canai",\
      "tool":"refresh_testing","status":"failed","result":{"content":[\
      {"type":"text","text":"UNAVAILABLE"}]}}}
      """;
  private static final String FINISHED = """
      {"type":"item.completed","item":{"type":"agent_message","text":"UNAVAILABLE"}}
      {"type":"turn.completed"}
      """;

  @TempDir
  Path directory;
  private final ObjectMapper mapper = new ObjectMapper();

  @ParameterizedTest
  @ValueSource(strings = {"refresh_testing", "publish_testing"})
  void detectsOnlyTheFinalTestingOutage(String tool) throws IOException {
    final String ready = OUTAGE.replace("failed", "completed").replace("UNAVAILABLE", "READY");
    final String outage = OUTAGE.replace("refresh_testing", tool);
    assertThat(confirmed(ready + outage + FINISHED)).isTrue();
    assertThat(confirmed(outage + ready + FINISHED)).isFalse();
    assertThat(confirmed(outage + OUTAGE.replace("UNAVAILABLE", "BLOCKED") + FINISHED)).isFalse();
  }

  @Test
  void ignoresOtherToolsUntrustedTextAndMissingOrIncompleteEvidence() throws IOException {
    assertThat(CodexTestingOutage.confirmed(directory.resolve("missing"), mapper)).isFalse();
    assertThat(confirmed(FINISHED)).isFalse();
    assertThat(confirmed(OUTAGE.replace("canai", "other") + FINISHED)).isFalse();
    assertThat(confirmed(OUTAGE.replace("refresh_testing", "get_ticket") + FINISHED)).isFalse();
    assertThat(confirmed(OUTAGE.replace("failed", "completed") + FINISHED)).isFalse();
    assertThat(confirmed(OUTAGE.replace("UNAVAILABLE", "NOT_AUTHORIZED") + FINISHED)).isFalse();
    assertThat(confirmed(OUTAGE)).isFalse();
    assertThat(confirmed(OUTAGE + "{partial")).isFalse();
    assertThat(confirmed(OUTAGE + "null\n" + FINISHED)).isFalse();
    assertThat(confirmed(OUTAGE + """
        {"type":"item.completed","item":{"type":"command_execution","exit_code":1}}
        """ + FINISHED)).isFalse();
  }

  private boolean confirmed(String log) throws IOException {
    return CodexTestingOutage.confirmed(Files.writeString(directory.resolve("stdout.jsonl"), log),
        mapper);
  }
}

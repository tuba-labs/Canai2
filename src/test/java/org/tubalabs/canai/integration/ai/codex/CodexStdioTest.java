package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import org.junit.jupiter.api.Test;

class CodexStdioTest {
  @Test
  void keepsTheNextAnswerWhenAnEncodedToolResultExceedsTheParserLimit() throws IOException {
    final JsonMapper mapper = new JsonMapper();
    mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
        .maxStringLength(1024).build());
    final Process process = mock(Process.class);
    when(process.inputReader(UTF_8)).thenReturn(new BufferedReader(new StringReader("""
        {"method":"item/completed","params":{"item":{"result":"%s","type":"mcpToolCall"}}}
        {"method":"item/completed","params":{"item":{"type":"agentMessage","text":"Answer"}}}
        """.formatted("x".repeat(20000)))));
    final CodexStdio rpc = new CodexStdio(process, mapper);
    assertThat(rpc.next().at("/params/item/text").asText()).isEqualTo("Answer");
  }
}

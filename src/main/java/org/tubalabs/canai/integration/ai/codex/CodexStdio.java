package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import lombok.Getter;
import lombok.experimental.Accessors;

/** One JSON object per line. Cancellation may write concurrently with the session reader. */
final class CodexStdio {
  private final ObjectMapper json;
  @Getter
  @Accessors(fluent = true)
  private final ObjectReader reader;
  private final BufferedReader input;
  private final BufferedWriter output;

  CodexStdio(Process process, ObjectMapper json) {
    this.json = json;
    reader = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    input = process.inputReader(StandardCharsets.UTF_8);
    output = process.outputWriter(StandardCharsets.UTF_8);
  }

  JsonNode next() throws IOException {
    while (true) {
      final String line = input.readLine();
      if (line == null) {
        throw new EOFException("Codex closed the app server connection.");
      }
      final JsonNode message = reader.readTree(line);
      if (message == null || !message.isObject()) {
        throw new IOException("Invalid Codex server message.");
      }
      if (!message.has("id") || !message.has("method")) {
        return message;
      }
      // This non-interactive client cannot grant approvals or supply credentials.
      write(Map.of("id", message.get("id"), "error",
          Map.of("code", -32601, "message", "Method not supported")));
    }
  }

  synchronized void write(Object message) throws IOException {
    output.write(json.writeValueAsString(message));
    output.write('\n');
    output.flush();
  }
}

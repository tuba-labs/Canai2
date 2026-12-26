package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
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
    this(process, json, 0);
  }

  CodexStdio(Process process, ObjectMapper json, int mediaBytes) {
    this.json = json;
    reader = reader(json, mediaBytes).with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    input = process.inputReader(StandardCharsets.UTF_8);
    output = process.outputWriter(StandardCharsets.UTF_8);
  }

  private static ObjectReader reader(ObjectMapper json, int mediaBytes) {
    final StreamReadConstraints limits = json.getFactory().streamReadConstraints();
    final long encoded = (mediaBytes + 2L) / 3 * 4;
    if (encoded <= limits.getMaxStringLength()) {
      return json.reader();
    }
    final JsonFactory factory = json.getFactory().copy();
    factory.setStreamReadConstraints(limits.rebuild()
        .maxStringLength((int) Math.min(encoded, Integer.MAX_VALUE)).build());
    return json.reader().with(factory);
  }

  JsonNode next() throws IOException {
    return next(null);
  }

  JsonNode next(CodexApprovals approvals) throws IOException {
    while (true) {
      final String line = input.readLine();
      if (line == null) {
        throw new EOFException("Codex closed the app server connection.");
      }
      final JsonNode message;
      try {
        message = reader.readTree(line);
      } catch (final StreamConstraintsException tooLarge) {
        // Skip oversized media blocks without dropping the following answer. Pointer
        // filtering skips unrelated string values without materializing their contents.
        if (mediaEvent(line)) {
          continue;
        }
        throw tooLarge;
      }
      if (message == null || !message.isObject()) {
        throw new IOException("Invalid Codex server message.");
      }
      if (!message.has("id") || !message.has("method")) {
        return message;
      }
      if (approvals != null && approvals.request(message)) {
        continue;
      }
      write(Map.of("id", message.get("id"), "error",
          Map.of("code", -32601, "message", "Method not supported")));
    }
  }

  private boolean mediaEvent(String line) throws IOException {
    final ObjectReader filter = reader.without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    final JsonNode method = filter.at("/method").readTree(line);
    if (method == null || !"item/completed".equals(method.textValue())) {
      return false;
    }
    final JsonNode type = filter.at("/params/item/type").readTree(line);
    return type != null && ("imageGeneration".equals(type.textValue())
        || "mcpToolCall".equals(type.textValue()));
  }

  synchronized void write(Object message) throws IOException {
    output.write(json.writeValueAsString(message));
    output.write('\n');
    output.flush();
  }
}

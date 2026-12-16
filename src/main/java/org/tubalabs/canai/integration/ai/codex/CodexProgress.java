package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.OptionalInt;

/** Incremental JSONL reader. Only complete, small agent messages can report progress. */
final class CodexProgress {
  private static final int MAX_LINE = 4096;
  private final Path stdout;
  private final ObjectReader json;
  private final ByteArrayOutputStream line = new ByteArrayOutputStream();
  private long offset;
  private OptionalInt latest = OptionalInt.empty();

  CodexProgress(Path stdout, ObjectMapper mapper) {
    this.stdout = stdout;
    json = mapper.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  }

  synchronized OptionalInt read() {
    try (final SeekableByteChannel log = Files.newByteChannel(stdout, StandardOpenOption.READ,
        LinkOption.NOFOLLOW_LINKS)) {
      final long end = log.size();
      log.position(offset);
      final ByteBuffer buffer = ByteBuffer.allocate(8192);
      while (offset < end && log.read(buffer) > 0) {
        buffer.flip();
        while (buffer.hasRemaining()) {
          final byte next = buffer.get();
          if (next == '\n') {
            if (line.size() <= MAX_LINE) {
              accept(line.toByteArray());
            }
            line.reset();
          } else if (line.size() <= MAX_LINE) {
            line.write(next);
          }
        }
        offset = log.position();
        buffer.clear();
      }
    } catch (final IOException ignored) {
      // Optional telemetry must never interrupt the run.
    }
    return latest;
  }

  private void accept(byte[] bytes) {
    try {
      final JsonNode event = json.readTree(bytes);
      if (event == null || !"item.completed".equals(event.path("type").textValue())) {
        return;
      }
      final JsonNode item = event.path("item");
      if (!"agent_message".equals(item.path("type").textValue())
          || !item.path("text").isTextual()) {
        return;
      }
      final JsonNode update = json.readTree(item.path("text").textValue());
      if (update == null || !update.isObject() || update.size() != 1) {
        return;
      }
      final JsonNode value = update.path("progress");
      if (value.isIntegralNumber() && value.canConvertToInt()
          && value.intValue() >= 0 && value.intValue() < 100) {
        latest = OptionalInt.of(value.intValue());
      }
    } catch (final IOException ignored) {
      // Other stdout lines and normal agent prose are not progress messages.
    }
  }
}

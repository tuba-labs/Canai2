package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

/** Timestamp command events on arrival while preserving the byte-for-byte live log. */
final class CodexOutput {
  private static final int MAX_PROGRESS_EVENT = 4096;
  private static final int MAX_EVENT = 4 * 1024 * 1024;
  private final ObjectReader json;
  private final CodexTiming timing;
  private final CodexProgress progress;
  private final CodexTools tools;
  private final CodexUsage usage;
  private final ByteArrayOutputStream line = new ByteArrayOutputStream();

  CodexOutput(ObjectMapper mapper, CodexTiming timing, CodexProgress progress) {
    this(mapper, timing, progress, new RunCounters(), new CodexUsage());
  }

  CodexOutput(ObjectMapper mapper, CodexTiming timing, CodexProgress progress,
      RunCounters counters, CodexUsage usage) {
    this.usage = usage;
    tools = new CodexTools(counters);
    json = mapper.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    this.timing = timing;
    this.progress = progress;
  }

  void capture(InputStream input, Path path) {
    try (input; final OutputStream log = Files.newOutputStream(path, LinkOption.NOFOLLOW_LINKS)) {
      final byte[] buffer = new byte[8192];
      for (int count; (count = input.read(buffer)) >= 0; ) {
        final long time = timing.elapsedMs();
        log.write(buffer, 0, count);
        events(buffer, count, time);
      }
      accept(timing.elapsedMs(), false);
    } catch (final IOException e) {
      throw new AgentException("Could not record Codex output at " + path, e);
    }
  }

  private void events(byte[] buffer, int count, long time) {
    int start = 0;
    for (int i = 0; i < count; i++) {
      if (buffer[i] == '\n') {
        append(buffer, start, i - start);
        accept(time, true);
        line.reset();
        start = i + 1;
      }
    }
    append(buffer, start, count - start);
  }

  private void append(byte[] buffer, int start, int length) {
    if (line.size() <= MAX_EVENT) {
      line.write(buffer, start, length);
    }
  }

  private void accept(long time, boolean terminated) {
    if (line.size() == 0 || line.size() > MAX_EVENT) {
      return;
    }
    try {
      final JsonNode event = json.readTree(line.toByteArray());
      if (event == null) {
        return;
      }
      timing.command(event, time);
      if ("item.completed".equals(event.path("type").asText())) {
        tools.completed(event.path("item"));
      } else if ("turn.completed".equals(event.path("type").asText())) {
        usage.complete(event.path("usage"));
      }
      if (terminated && line.size() <= MAX_PROGRESS_EVENT) {
        progress.accept(event, json, timing, time);
      }
    } catch (final IOException ignored) {
      // Malformed diagnostics are still available in stdout.jsonl.
    }
  }
}

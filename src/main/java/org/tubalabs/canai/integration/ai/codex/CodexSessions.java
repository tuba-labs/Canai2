package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Resolve only an explicit Codex session. Never select the latest file or search by workspace. */
final class CodexSessions {
  private final RepositoryFiles files;
  private final Path sessions;
  private final ObjectReader json;

  CodexSessions(Path home, ObjectMapper mapper) throws IOException {
    files = new RepositoryFiles(home);
    sessions = home.toAbsolutePath().normalize().resolve("sessions");
    json = mapper.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  }

  Path find(UUID id) throws IOException {
    final String suffix = "-" + id + ".jsonl";
    // Modern session IDs include the creation instant. Avoid walking years of unrelated sessions.
    final Path directory = id.version() == 7 ? day(id) : sessions;
    files.requireDirectory(directory);
    try (final Stream<Path> paths = Files.find(directory, 4,
        (path, attrs) -> attrs.isRegularFile() && path.getFileName().toString().endsWith(suffix))) {
      final List<Path> matches = paths.limit(2).toList();
      if (matches.size() != 1) {
        throw new IOException("Missing or ambiguous Codex session.");
      }
      return matches.getFirst();
    }
  }

  private Path day(UUID id) {
    final Instant created = Instant.ofEpochMilli(id.getMostSignificantBits() >>> 16);
    final LocalDate day = LocalDate.ofInstant(created, ZoneId.systemDefault());
    return sessions.resolve(day.format(DateTimeFormatter.ofPattern("uuuu/MM/dd")));
  }

  BufferedReader open(Path path, long offset) throws IOException {
    final InputStream input = files.input(path);
    try {
      input.skipNBytes(offset);
      return new BufferedReader(new InputStreamReader(input, UTF_8));
    } catch (final IOException failure) {
      input.close();
      throw failure;
    }
  }

  JsonNode header(BufferedReader lines, UUID id) throws IOException {
    final JsonNode meta = json.readTree(lines.readLine());
    if (!"session_meta".equals(meta.path("type").textValue())
        || !id.toString().equals(meta.path("payload").path("id").textValue())) {
      throw new IOException("Unexpected Codex session identity.");
    }
    return meta.get("payload");
  }

  JsonNode next(BufferedReader lines) throws IOException {
    for (String line; (line = lines.readLine()) != null; ) {
      if (line.contains("\"token_count\"") || line.contains("\"task_started\"")
          || line.contains("\"task_complete\"")) {
        final JsonNode event = json.readTree(line);
        if ("event_msg".equals(event.path("type").textValue())) {
          return event.path("payload");
        }
      }
    }
    return null;
  }
}

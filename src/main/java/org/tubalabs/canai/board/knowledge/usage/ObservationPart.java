package org.tubalabs.canai.board.knowledge.usage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.tubalabs.canai.board.knowledge.usage.UsageFiles.JSON;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Replacements stay in their original part, even when completion adds a longer engine name. */
@RequiredArgsConstructor
final class ObservationPart {
  // TicketFields bounds engine strings at 384 UTF-16 units (at most six JSON bytes each).
  private static final int PENDING_BYTES = 4096;
  private final RepositoryFiles files;
  private final Path path;
  private final long limit;
  private final StringBuilder content = new StringBuilder();
  private long reserved;
  private boolean changed;

  @FunctionalInterface
  private interface LineReader {
    void accept(String line, ObservationDbo row) throws IOException;
  }

  private void scan(LineReader reader) throws IOException {
    try (final BufferedReader input = new BufferedReader(
        new InputStreamReader(BoardFileSize.limit(files.input(path)), UTF_8.newDecoder()))) {
      String line;
      while ((line = input.readLine()) != null) {
        final ObservationDbo row = JSON.readValue(line, ObservationDbo.class);
        if (row == null) {
          throw new IOException("Missing knowledge observation in " + path);
        }
        reader.accept(line, row);
      }
    }
  }

  void read(Consumer<ObservationDbo> collect) throws IOException {
    scan((line, row) -> collect.accept(row));
  }

  void update(Map<ObservationDbo.Id, ObservationDbo> changes) throws IOException {
    scan((line, saved) -> {
      final ObservationDbo next = changes.remove(saved.id());
      if (next != null && !saved.sameRequest(next)) {
        throw new IOException("Inconsistent knowledge exchange " + saved.id());
      }
      if (next != null && saved.completed().isEmpty() && next.completed().isPresent()) {
        if (!append(next)) {
          throw new IOException("Knowledge completion exceeds reserved space.");
        }
      } else if (!add(saved, line)) {
        throw new IOException("Oversized knowledge history " + path);
      }
    });
  }

  boolean append(ObservationDbo row) throws IOException {
    if (!add(row, JSON.writeValueAsString(row))) {
      return false;
    }
    changed = true;
    return true;
  }

  private boolean add(ObservationDbo row, String line) {
    final int bytes = line.getBytes(UTF_8).length + 1;
    final int space = row.completed().isEmpty() ? Math.max(bytes, PENDING_BYTES) : bytes;
    if (reserved + space > limit) {
      return false;
    }
    reserved += space;
    content.append(line).append('\n');
    return true;
  }

  void save() throws IOException {
    if (changed) {
      files.writeText(path, content.toString());
    }
  }
}

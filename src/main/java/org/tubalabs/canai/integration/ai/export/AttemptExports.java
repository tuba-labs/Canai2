package org.tubalabs.canai.integration.ai.export;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** Owned by one invocation through reply validation and synchronous collection. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class AttemptExports implements AutoCloseable {
  private static final int MAX_FILES = 10;
  private final ExportStorage storage;
  private final int fileBytes;
  private final int runBytes;
  private final UUID attempt;
  private final Map<UUID, Output> outputs = new LinkedHashMap<>();
  private int total;
  private boolean closed;

  public record Metadata(UUID fileId, String name, int size) {
  }

  private record Output(String name, String mimeType, ExportBuffer buffer) {
  }

  public synchronized Metadata generate(ExportRequest request, Supplier<Stream<String>> discussion)
      throws IOException {
    return store(request.name(), "application/octet-stream", request.byteCount(),
        buffer -> request.write(buffer, discussion));
  }

  @FunctionalInterface
  public interface Validation {
    void verify(InputStream input) throws IOException;
  }

  public synchronized void register(String extension, String mimeType, InputStream content,
      Validation validation) throws IOException {
    final String name = "media-" + (outputs.size() + 1) + "." + extension;
    store(name, mimeType, null, buffer -> {
      content.transferTo(buffer);
      try (final InputStream input = buffer.input()) {
        validation.verify(input);
      }
    });
  }

  public synchronized List<Metadata> media() {
    return outputs.entrySet().stream()
        .filter(entry -> !entry.getValue().mimeType().equals("application/octet-stream"))
        .map(entry -> new Metadata(entry.getKey(), entry.getValue().name(),
            entry.getValue().buffer().size())).toList();
  }

  @FunctionalInterface
  private interface Writer {
    void write(ExportBuffer buffer) throws IOException;
  }

  private Metadata store(String name, String mimeType, Integer bytes, Writer writer)
      throws IOException {
    if (closed || outputs.size() >= MAX_FILES) {
      throw new ExportException("No more files can be generated in this attempt.");
    }
    final int limit = Math.min(fileBytes, runBytes - total);
    if (limit == 0 || bytes != null && bytes > limit) {
      throw new ExportException("Export exceeds the remaining byte limit of " + limit + ".");
    }
    final ExportBuffer buffer = new ExportBuffer(storage, limit);
    try {
      writer.write(buffer);
      // The agent replays the same ordered media after a handover. Preserve issued file IDs.
      final UUID id = mimeType.equals("application/octet-stream") ? UUID.randomUUID()
          : UUID.nameUUIDFromBytes((attempt + "/" + name).getBytes(StandardCharsets.UTF_8));
      outputs.put(id, new Output(name, mimeType, buffer));
      total += buffer.size();
      return new Metadata(id, name, buffer.size());
    } catch (final IOException | RuntimeException | Error failure) {
      buffer.discard();
      throw failure;
    }
  }

  private Output require(UUID id, String name) {
    final Output output = outputs.get(id);
    if (output == null || !output.name().equals(name)) {
      throw new ExportException("Unknown file for this attempt. Generate the file again.");
    }
    return output;
  }

  public synchronized InputStream collect(UUID id, String name) {
    return require(id, name).buffer().input();
  }

  public synchronized String mimeType(UUID id, String name) {
    return require(id, name).mimeType();
  }

  public synchronized int size(UUID id, String name) {
    return require(id, name).buffer().size();
  }

  public void checkSelection(int count, long size, long combined) {
    if (count > MAX_FILES || size > fileBytes || combined > runBytes) {
      throw new ExportException("Answer exceeds the export count or byte limit.");
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
    outputs.values().forEach(output -> output.buffer().discard());
    outputs.clear();
  }
}

package org.tubalabs.canai.integration.ai.export;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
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
  private final Map<UUID, Output> outputs = new HashMap<>();
  private int total;
  private boolean closed;

  public record Metadata(UUID fileId, String name, int size) {
  }

  private record Output(String name, ExportBuffer buffer) {
  }

  public synchronized Metadata generate(ExportRequest request, Supplier<Stream<String>> discussion)
      throws IOException {
    if (closed || outputs.size() >= MAX_FILES) {
      throw new ExportException("No more files can be generated in this attempt.");
    }
    final int limit = Math.min(fileBytes, runBytes - total);
    if (limit == 0 || request.byteCount() != null && request.byteCount() > limit) {
      throw new ExportException("Export exceeds the remaining byte limit of " + limit + ".");
    }
    final ExportBuffer buffer = new ExportBuffer(storage, limit);
    try {
      request.write(buffer, discussion);
      final UUID id = UUID.randomUUID();
      outputs.put(id, new Output(request.name(), buffer));
      total += buffer.size();
      return new Metadata(id, request.name(), buffer.size());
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

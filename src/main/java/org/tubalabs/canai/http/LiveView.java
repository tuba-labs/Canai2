package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

/** Owned by one stream writer. The first read is complete, later reads are relative to it. */
public record LiveView(Set<String> boards, Reader reader) {
  public LiveView {
    boards = Set.copyOf(boards);
  }

  public Optional<Object> read() throws IOException {
    return reader.read();
  }

  @FunctionalInterface
  public interface Reader {
    Optional<Object> read() throws IOException;
  }
}

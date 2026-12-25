package org.tubalabs.canai.integration.ai.export;

import java.util.UUID;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Temporary output lives only in this process. Charge pages before allocating them. */
@Component
@Accessors(fluent = true)
public final class ExportStorage {
  @Getter
  private final int fileBytes;
  @Getter
  private final int runBytes;
  private int available;

  public ExportStorage(@Value("${canai.exports.file-bytes:16777216}") int fileBytes,
      @Value("${canai.exports.run-bytes:33554432}") int runBytes,
      @Value("${canai.exports.temporary-bytes:67108864}") int temporaryBytes) {
    if (fileBytes < 1 || runBytes < 1 || temporaryBytes < 1) {
      throw new IllegalArgumentException("Export limits must be positive.");
    }
    this.fileBytes = fileBytes;
    this.runBytes = runBytes;
    available = temporaryBytes;
  }

  public AttemptExports open() {
    return open(UUID.randomUUID());
  }

  public AttemptExports open(UUID attempt) {
    return new AttemptExports(this, fileBytes, runBytes, attempt);
  }

  synchronized void reserve(int bytes) {
    if (bytes > available) {
      throw new ExportException("Temporary export storage is full. Try a smaller export later.");
    }
    available -= bytes;
  }

  synchronized void release(int bytes) {
    available += bytes;
  }
}

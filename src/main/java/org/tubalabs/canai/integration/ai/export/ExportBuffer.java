package org.tubalabs.canai.integration.ai.export;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** A private, append-only output. Collection reads the same pages without a second copy. */
@RequiredArgsConstructor
final class ExportBuffer extends OutputStream {
  private final ExportStorage storage;
  private final int maximum;
  private final List<byte[]> pages = new ArrayList<>();
  private int size;

  int size() {
    return size;
  }

  @Override
  public void write(int value) {
    write(new byte[]{(byte) value}, 0, 1);
  }

  @Override
  public void write(byte[] source, int offset, int length) {
    if (length > maximum - size) {
      throw new ExportException("Export exceeds the file or run byte limit.");
    }
    if (Thread.currentThread().isInterrupted()) {
      throw new ExportException("Export interrupted.");
    }
    // Both producers write buffered chunks. Charge only the bytes in the final chunk.
    storage.reserve(length);
    size += length;
    pages.add(Arrays.copyOfRange(source, offset, offset + length));
  }

  InputStream input() {
    return new SequenceInputStream(Collections.enumeration(
        pages.stream().map(ByteArrayInputStream::new).toList()));
  }

  void discard() {
    pages.clear();
    storage.release(size);
    size = 0;
  }
}

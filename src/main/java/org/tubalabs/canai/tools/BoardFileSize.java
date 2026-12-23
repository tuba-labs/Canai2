package org.tubalabs.canai.tools;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Per-blob limit shared by ticket staging and board synchronization. */
public final class BoardFileSize {
  public static final long MAX_BYTES = 50L * 1024 * 1024;

  private BoardFileSize() {
  }

  public static void requireFits(long bytes) {
    if (bytes > MAX_BYTES) {
      throw new IllegalArgumentException(
          "Ticket attachments must be 50 MiB or smaller each. Remove or reduce the large file.");
    }
  }

  /** Check bytes read during copying even if the declared size is absent or has changed. */
  public static InputStream limit(InputStream source) {
    return new FilterInputStream(source) {
      private long size;

      @Override
      public int read() throws IOException {
        final int value = super.read();
        if (value != -1) {
          requireFits(++size);
        }
        return value;
      }

      @Override
      public int read(byte[] buffer, int offset, int length) throws IOException {
        final int count = super.read(buffer, offset, length);
        if (count > 0) {
          size += count;
          requireFits(size);
        }
        return count;
      }
    };
  }
}

package org.tubalabs.canai.app.report.video.webm;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Read only bounded slices. Never allocate based on a declared element size. */
record Ebml(int id, ByteBuffer data) {
  static Ebml next(ByteBuffer source) throws IOException {
    final int id = Math.toIntExact(integer(source, true));
    final long length = integer(source, false);
    final int size = length == -1 && (id == 0x18538067 || id == 0x1f43b675)
        ? source.remaining() : Math.toIntExact(length);
    final ByteBuffer value = source.slice(source.position(), size);
    source.position(source.position() + size);
    return new Ebml(id, value);
  }

  private static long integer(ByteBuffer source, boolean identifier) throws IOException {
    final int first = Byte.toUnsignedInt(source.get());
    final int more = Integer.numberOfLeadingZeros(first) - 24;
    require(more <= (identifier ? 3 : 7));
    long value = identifier ? first : first & (127 >> more);
    for (int i = 0; i < more; i++) {
      value = (value << 8) | Byte.toUnsignedInt(source.get());
    }
    return !identifier && value == (1L << (7 * (more + 1))) - 1 ? -1 : value;
  }

  int number() throws IOException {
    require(data.hasRemaining() && data.remaining() <= 4);
    long value = 0;
    while (data.hasRemaining()) {
      value = (value << 8) | Byte.toUnsignedInt(data.get());
    }
    return Math.toIntExact(value);
  }

  boolean matches(String text) {
    return data.equals(StandardCharsets.US_ASCII.encode(text));
  }

  static void require(boolean valid) throws IOException {
    if (!valid) {
      throw new IOException("Unsupported recording.");
    }
  }
}

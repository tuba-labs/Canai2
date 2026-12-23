package org.tubalabs.canai.integration.ai.export;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.tubalabs.canai.tools.PortableFilename;

/** Closed recipes over numbers and the visible discussion. No paths, scripts or file bodies. */
public record ExportRequest(String name, Format format, Integer byteCount, Integer start,
                            Integer step) {
  public enum Format {
    SEQUENCE, DISCUSSION
  }

  public ExportRequest {
    if (name == null || name.codePointCount(0, name.length()) > 120
        || !PortableFilename.valid(name) || format == null) {
      throw new ExportException("Choose a portable filename and an export format.");
    }
    if (format == Format.SEQUENCE) {
      if (byteCount == null || byteCount < 1 || !octet(start) || !octet(step)) {
        throw new ExportException("Choose a positive byteCount and byte values from 0 to 255.");
      }
    } else if (byteCount != null || start != null || step != null) {
      throw new ExportException("Only SEQUENCE takes byteCount, start and step.");
    }
  }

  private static boolean octet(Integer value) {
    return value == null || value >= 0 && value <= 255;
  }

  void write(OutputStream output, Supplier<Stream<String>> discussion) throws IOException {
    switch (format) {
      case SEQUENCE -> sequence(output);
      case DISCUSSION -> {
        try (final OutputStreamWriter writer = new OutputStreamWriter(output,
            StandardCharsets.UTF_8)) {
          final Iterator<String> messages = discussion.get().iterator();
          while (messages.hasNext()) {
            writer.write(messages.next());
            writer.write("\n\n");
          }
        }
      }
    }
  }

  private void sequence(OutputStream output) throws IOException {
    final byte[] pattern = new byte[8192];
    final int first = start == null ? 0 : start;
    final int increment = step == null ? 1 : step;
    for (int i = 0; i < pattern.length; i++) {
      pattern[i] = (byte) (first + i * increment);
    }
    for (int left = byteCount; left > 0; left -= pattern.length) {
      output.write(pattern, 0, Math.min(left, pattern.length));
    }
  }
}

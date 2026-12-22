package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;

/** One VP8 track and optional Opus audio, millisecond timestamps, un-laced blocks. */
public final class WebmRecording {
  public static final int LIMIT = 16 * 1024 * 1024;

  public byte[] sanitize(byte[] input) throws IOException {
    require(input.length <= LIMIT);
    try {
      return read(new EbmlReader(), ByteBuffer.wrap(input));
    } catch (final BufferUnderflowException | BufferOverflowException | IndexOutOfBoundsException
        | ArithmeticException invalid) {
      throw new IOException("Malformed or oversized recording.", invalid);
    }
  }

  private byte[] read(EbmlReader reader, ByteBuffer file) throws IOException {
    WebmFrames frames = null;
    final Ebml header = reader.next(file);
    require(header.id() == 0x1a45dfa3 && reader.field(header, 0x4282).matches("webm"));
    final Ebml segment = reader.next(file);
    require(segment.id() == 0x18538067 && !file.hasRemaining());
    final ByteBuffer body = segment.data();
    boolean info = false;
    while (body.hasRemaining()) {
      final Ebml element = reader.next(body);
      switch (element.id()) {
        case 0x1549a966 -> {
          require(!info);
          information(reader, element.data());
          info = true;
        }
        case 0x1654ae6b -> {
          require(frames == null);
          frames = new WebmFrames(WebmTracks.read(reader, element.data()));
        }
        case 0x1f43b675 -> {
          require(frames != null);
          cluster(reader, element.data(), frames);
        }
        default -> {
          // Drop tags, attachments, indexes, padding and other metadata.
        }
      }
    }
    require(info && frames != null);
    return frames.write();
  }

  private void information(EbmlReader reader, ByteBuffer data) throws IOException {
    while (data.hasRemaining()) {
      final Ebml item = reader.next(data);
      if (item.id() == 0x2ad7b1) {
        require(item.number() == 1_000_000);
      } else if (item.id() == 0x4489) {
        final double duration = item.data().remaining() == 4
            ? item.data().getFloat() : item.data().getDouble();
        require(duration >= 0 && duration <= 30000);
      }
    }
  }

  private void cluster(EbmlReader reader, ByteBuffer data, WebmFrames frames)
      throws IOException {
    int base = -1;
    while (data.hasRemaining()) {
      final Ebml item = reader.next(data);
      switch (item.id()) {
        case 0xe7 -> base = item.number();
        case 0xa3, 0xa0 -> {
          require(base >= 0 && base <= 30000);
          final boolean group = item.id() == 0xa0;
          frames.add(group ? reader.field(item, 0xa1).data() : item.data(), base, group);
        }
        case 0x1f43b675 -> {
          // Another cluster inside a streaming cluster of unknown length.
          data = item.data();
          base = -1;
        }
        default -> {
          // No auxiliary data is copied to the upload.
        }
      }
    }
  }
}

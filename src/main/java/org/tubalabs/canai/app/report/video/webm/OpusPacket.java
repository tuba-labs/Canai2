package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Check RFC 6716 section 3 framing without decoding the audio. */
final class OpusPacket {
  private OpusPacket() {
  }

  static int samples(ByteBuffer packet) throws IOException {
    final ByteBuffer data = packet.slice();
    final int toc = octet(data);
    final int config = toc >> 3;
    final int code = toc & 3;
    final int control = code == 3 ? octet(data) : 0;
    final int count = switch (code) {
      case 0 -> 1;
      case 3 -> control & 63;
      default -> 2;
    };
    final int samples = count * frameSamples(config);
    require(samples > 0 && samples <= 5760); // At most 120 ms at 48 kHz.
    if ((control & 64) != 0) {
      checkPadding(data);
    }
    if (code == 2 || (control & 128) != 0) {
      int declared = 0;
      for (int i = 1; i < count; i++) {
        final int size = octet(data);
        declared += size < 252 ? size : size + 4 * octet(data);
      }
      require(declared <= data.remaining() && data.remaining() - declared <= 1275);
    } else {
      require(data.remaining() % count == 0 && data.remaining() / count <= 1275);
    }
    require(data.hasRemaining());
    return samples;
  }

  private static int frameSamples(int config) {
    if (config < 12) {
      return (config & 3) == 3 ? 2880 : 480 << (config & 3);
    }
    return config < 16 ? 480 << (config & 1) : 120 << (config & 3);
  }

  private static void checkPadding(ByteBuffer data) throws IOException {
    int length;
    do {
      length = octet(data);
      final int padding = length == 255 ? 254 : length;
      require(padding <= data.remaining());
      for (int i = 0; i < padding; i++) {
        require(data.get(data.limit() - 1) == 0);
        data.limit(data.limit() - 1);
      }
    } while (length == 255);
  }

  private static int octet(ByteBuffer data) throws IOException {
    require(data.hasRemaining());
    return Byte.toUnsignedInt(data.get());
  }
}

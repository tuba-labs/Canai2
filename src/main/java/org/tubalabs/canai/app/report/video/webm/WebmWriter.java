package org.tubalabs.canai.app.report.video.webm;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.tubalabs.canai.app.report.video.webm.WebmRecording.Frame;

/** Rebuild the envelope from known fields. Only VP8 packets survive from the input. */
final class WebmWriter {
  private ByteBuffer output;

  byte[] write(int width, int height, int duration, List<Frame> frames) {
    final int packets = frames.stream().mapToInt(frame -> frame.data().remaining() + 9).sum();
    output = ByteBuffer.allocate(Math.min(WebmRecording.LIMIT, packets + 256));
    // WebM header, version 2. Millisecond scale and the writing and muxing applications.
    hex("1a45dfa39f4286810142f7810142f2810442f381084282847765626d4287810242858102");
    final int segment = begin("18538067");
    final int info = begin("1549a966");
    hex("2ad7b1830f42404d808543616e616957418543616e6169448988");
    output.putDouble(duration);
    end(info);
    final int tracks = begin("1654ae6b");
    final int track = begin("ae");
    hex("d7810173c581018381018685565f565038");
    final int video = begin("e0");
    hex("b082");
    output.putShort((short) width);
    hex("ba82");
    output.putShort((short) height);
    end(video);
    end(track);
    end(tracks);
    final int cluster = begin("1f43b675");
    hex("e78100");
    for (final Frame frame : frames) {
      final int block = begin("a3");
      output.put((byte) 0x81).putShort((short) frame.time()).put((byte) (frame.key() ? 128 : 0));
      output.put(frame.data());
      end(block);
    }
    end(cluster);
    end(segment);
    return Arrays.copyOf(output.array(), output.position());
  }

  private int begin(String id) {
    hex(id);
    final int offset = output.position();
    output.putInt(0);
    return offset;
  }

  private void end(int offset) {
    output.putInt(offset, 0x10000000 | (output.position() - offset - 4));
  }

  private void hex(String bytes) {
    output.put(HexFormat.of().parseHex(bytes));
  }
}

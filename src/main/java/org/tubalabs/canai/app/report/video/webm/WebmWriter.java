package org.tubalabs.canai.app.report.video.webm;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.tubalabs.canai.app.report.video.webm.WebmFrames.Frame;

/** Rebuild the envelope from known fields. Only validated media packets survive. */
final class WebmWriter {
  private ByteBuffer output;

  byte[] write(WebmTracks streams, int duration, List<Frame> frames) {
    final int packets = frames.stream().mapToInt(frame -> frame.data().remaining() + 9).sum();
    output = ByteBuffer.allocate(Math.min(WebmRecording.LIMIT, packets + 512));
    // Opus codec delay and seek pre-roll require WebM version 4.
    hex("1a45dfa39f4286810142f7810142f2810442f381084282847765626d428781");
    output.put((byte) (streams.audio().isPresent() ? 4 : 2));
    hex("42858102");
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
    output.putShort((short) streams.width());
    hex("ba82");
    output.putShort((short) streams.height());
    end(video);
    end(track);
    streams.audio().ifPresent(this::audio);
    end(tracks);
    final int cluster = begin("1f43b675");
    hex("e78100");
    for (final Frame frame : frames) {
      final int block = begin("a3");
      output.put((byte) (0x80 | frame.track())).putShort((short) frame.time())
          .put((byte) (frame.key() ? 128 : 0));
      output.put(frame.data());
      end(block);
    }
    end(cluster);
    end(segment);
    return Arrays.copyOf(output.array(), output.position());
  }

  private void audio(OpusTrack audio) {
    final int track = begin("ae");
    // Track 2, A_OPUS, codec delay in nanoseconds, 80 ms seek pre-roll.
    hex("d7810273c581028381028686415f4f50555356aa84");
    output.putInt((int) (audio.preSkip() * 1_000_000_000L / 48000));
    hex("56bb84");
    output.putInt(80_000_000);
    // OpusHead v1, little-endian pre-skip and input rate, no gain or channel mapping.
    hex("63a2934f7075734865616401");
    output.put((byte) audio.channels()).putShort(Short.reverseBytes((short) audio.preSkip()));
    hex("80bb0000000000");
    final int settings = begin("e1");
    hex("b584");
    output.putFloat(48000);
    hex("9f81");
    output.put((byte) audio.channels());
    end(settings);
    end(track);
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

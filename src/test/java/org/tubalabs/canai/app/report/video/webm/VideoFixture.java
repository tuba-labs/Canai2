package org.tubalabs.canai.app.report.video.webm;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.report.video.webm.WebmFrames.Frame;

public final class VideoFixture {
  private VideoFixture() {
  }

  public static byte[] clip() {
    return clip(Optional.empty());
  }

  public static byte[] withAudio() {
    return clip(Optional.of(new OpusTrack(2, 2, 312)));
  }

  private static byte[] clip(Optional<OpusTrack> audio) {
    // Two solid green frames, 64 x 48.
    final byte[] green = HexFormat.of().parseHex(
        "b003009d012a4000300000070885858899848801241013ad501fc01fd01039dc0d6ae663cdc8"
            + "00fefbb02bffbf10538a4a9ffdf88bffe587e3fa93cffe562075");
    final List<Frame> frames = new ArrayList<>();
    frames.add(new Frame(1, 0, true, ByteBuffer.wrap(green)));
    if (audio.isPresent()) {
      frames.add(new Frame(2, 0, true, packet()));
    }
    frames.add(new Frame(1, 100, true, ByteBuffer.wrap(green)));
    if (audio.isPresent()) {
      frames.add(new Frame(2, 120, true, packet()));
    }
    return new WebmWriter().write(new WebmTracks(1, 64, 48, audio), 200, frames);
  }

  private static ByteBuffer packet() {
    // Three 20 ms constant-size Opus frames.
    return ByteBuffer.wrap(HexFormat.of().parseHex("ff03fffefffefffe"));
  }
}

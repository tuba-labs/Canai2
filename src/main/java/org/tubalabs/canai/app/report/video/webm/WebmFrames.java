package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** Validate each timeline independently and retain the original interleaving. */
@RequiredArgsConstructor
final class WebmFrames {
  private final WebmTracks tracks;
  private final List<Frame> frames = new ArrayList<>();
  private int videos;
  private int lastVideo = -33;
  private int lastAudio = -1;
  private int audioSamples;
  private int audioEnd;

  void add(ByteBuffer block, int base, boolean group) throws IOException {
    require(block.remaining() > 4);
    final int track = Byte.toUnsignedInt(block.get()) - 128;
    final int time = base + block.getShort();
    final int flags = Byte.toUnsignedInt(block.get());
    require((flags == 0 || flags == 128) && time >= 0 && time < 30000);
    if (track == tracks.video()) {
      video(block.slice(), time, flags, group);
    } else {
      require(tracks.audio().isPresent() && tracks.audio().get().number() == track);
      audio(block.slice(), time);
    }
  }

  private void audio(ByteBuffer opus, int time) throws IOException {
    require(time > lastAudio);
    final int samples = OpusPacket.samples(opus);
    audioSamples += samples;
    audioEnd = Math.max(audioEnd, time + (samples + 47) / 48);
    require(audioSamples <= 30000 * 48 && audioEnd <= 30000);
    frames.add(new Frame(2, time, true, opus));
    lastAudio = time;
  }

  private void video(ByteBuffer vp8, int time, int flags, boolean group) throws IOException {
    require(videos < 900 && time >= lastVideo + 33 && time <= 29967 && vp8.remaining() >= 3);
    final int tag = Byte.toUnsignedInt(vp8.get(0)) | Byte.toUnsignedInt(vp8.get(1)) << 8
        | Byte.toUnsignedInt(vp8.get(2)) << 16;
    final boolean key = (tag & 1) == 0;
    require((group || key == (flags == 128)) && (key || videos > 0) && (tag & 0x18) == 0x10
        && (tag >> 5) > 0 && (tag >> 5) + (key ? 10 : 3) < vp8.remaining());
    if (key) {
      require((vp8.getInt(2) & 0xffffff) == 0x9d012a
          && Short.reverseBytes(vp8.getShort(6)) == tracks.width()
          && Short.reverseBytes(vp8.getShort(8)) == tracks.height());
    }
    frames.add(new Frame(1, time, key, vp8));
    lastVideo = time;
    videos++;
  }

  byte[] write() throws IOException {
    require(videos >= 2);
    if (tracks.audio().isPresent()) {
      require(audioSamples > tracks.audio().get().preSkip());
    }
    return new WebmWriter().write(tracks, Math.max(lastVideo + 33, audioEnd), frames);
  }

  record Frame(int track, int time, boolean key, ByteBuffer data) {
  }
}

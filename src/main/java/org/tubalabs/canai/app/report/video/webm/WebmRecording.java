package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Single silent VP8 track, millisecond timestamps, un-laced blocks. */
public final class WebmRecording {
  public static final int LIMIT = 16 * 1024 * 1024;
  private final List<Frame> frames = new ArrayList<>();
  private int elements;
  private int width;
  private int height;
  private int last = -33;

  public byte[] sanitize(byte[] input) throws IOException {
    require(input.length <= LIMIT);
    final ByteBuffer file = ByteBuffer.wrap(input);
    final Ebml header = next(file);
    require(header.id() == 0x1a45dfa3 && field(header, 0x4282).matches("webm"));
    final Ebml segment = next(file);
    require(segment.id() == 0x18538067 && !file.hasRemaining());
    final ByteBuffer body = segment.data();
    boolean info = false;
    while (body.hasRemaining()) {
      final Ebml element = next(body);
      switch (element.id()) {
        case 0x1549a966 -> {
          require(!info);
          information(element.data());
          info = true;
        }
        case 0x1654ae6b -> track(element);
        case 0x1f43b675 -> cluster(element.data());
        default -> {
          // Drop tags, attachments, indexes, padding and other metadata.
        }
      }
    }
    require(info && frames.size() >= 2 && last <= 29967);
    return new WebmWriter().write(width, height, last + 33, frames);
  }

  private void information(ByteBuffer data) throws IOException {
    while (data.hasRemaining()) {
      final Ebml item = next(data);
      if (item.id() == 0x2ad7b1) {
        require(item.number() == 1_000_000);
      } else if (item.id() == 0x4489) {
        final double duration = item.data().remaining() == 4
            ? item.data().getFloat() : item.data().getDouble();
        require(duration >= 0 && duration <= 30000);
      }
    }
  }

  private void track(Ebml tracks) throws IOException {
    require(width == 0);
    final Ebml track = field(tracks, 0xae);
    require(field(track, 0xd7).number() == 1 && field(track, 0x83).number() == 1
        && field(track, 0x86).matches("V_VP8"));
    final Ebml video = field(track, 0xe0);
    width = field(video, 0xb0).number();
    height = field(video, 0xba).number();
    require(width > 0 && width <= 1280 && height > 0 && height <= 720);
  }

  private void cluster(ByteBuffer data) throws IOException {
    int base = -1;
    while (data.hasRemaining()) {
      final Ebml item = next(data);
      switch (item.id()) {
        case 0xe7 -> base = item.number();
        case 0xa3, 0xa0 -> {
          require(base >= 0 && base <= 30000 && width > 0);
          final boolean group = item.id() == 0xa0;
          frame(group ? field(item, 0xa1).data() : item.data(), base, group);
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

  private void frame(ByteBuffer block, int base, boolean group) throws IOException {
    require(block.get() == (byte) 0x81 && frames.size() < 900);
    final int time = base + block.getShort();
    final int flags = Byte.toUnsignedInt(block.get());
    require((flags == 0 || flags == 128) && time >= last + 33 && time < 30000);
    final ByteBuffer vp8 = block.slice();
    final int tag = Byte.toUnsignedInt(vp8.get(0)) | Byte.toUnsignedInt(vp8.get(1)) << 8
        | Byte.toUnsignedInt(vp8.get(2)) << 16;
    final boolean key = (tag & 1) == 0;
    require((group || key == (flags == 128)) && (key || !frames.isEmpty()) && (tag & 0x18) == 0x10
        && (tag >> 5) > 0 && (tag >> 5) + (key ? 10 : 3) < vp8.remaining());
    if (key) {
      require((vp8.getInt(2) & 0xffffff) == 0x9d012a
          && Short.reverseBytes(vp8.getShort(6)) == width
          && Short.reverseBytes(vp8.getShort(8)) == height);
    }
    frames.add(new Frame(time, key, vp8));
    last = time;
  }

  private Ebml field(Ebml parent, int id) throws IOException {
    final ByteBuffer data = parent.data().slice();
    Ebml match = null;
    while (data.hasRemaining()) {
      final Ebml item = next(data);
      if (item.id() == id) {
        require(match == null);
        match = item;
      }
    }
    require(match != null);
    return match;
  }

  private Ebml next(ByteBuffer data) throws IOException {
    require(++elements <= 10000);
    return Ebml.next(data);
  }

  record Frame(int time, boolean key, ByteBuffer data) {
  }
}

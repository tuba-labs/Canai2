package org.tubalabs.canai.app.report.video.webm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class WebmRecordingTest {
  @Test
  void dropsSourceMetadataAndValidatesTimingTrackAndCodec() throws IOException {
    final byte[] clip = VideoFixture.clip();
    final int app = index(clip, "43616e6169");
    clip[app] = 'X';
    final byte[] clean = new WebmRecording().sanitize(clip);
    assertThat(clean[app]).isEqualTo((byte) 'C');
    assertThat(new WebmRecording().sanitize(clean)).isEqualTo(clean);
    final byte[] duration = clip.clone();
    ByteBuffer.wrap(duration).putDouble(index(clip, "448988") + 3, 30001);
    assertThrows(IOException.class, () -> new WebmRecording().sanitize(duration));
    reject(clip, "838101", 2, 2);
    reject(clip, "565f565038", 4, '9');
    reject(clip, "b0820040", 2, 6);
    reject(clip, "81006480", 1, 120);
    reject(clip, "81006480", 2, 2);
    reject(clip, "81006480", 3, 130);
    reject(clip, "9d012a", 0, 1);
  }

  @Test
  void keepsInterleavedOpusPacketsAndTimingButRebuildsTrackMetadata() throws IOException {
    final byte[] clip = VideoFixture.withAudio();
    final int head = index(clip, "4f70757348656164");
    clip[head + 12] = 1;
    final WebmRecording sanitizer = new WebmRecording();
    final byte[] clean = sanitizer.sanitize(clip);
    assertThat(ByteBuffer.wrap(clean).order(ByteOrder.LITTLE_ENDIAN).getInt(head + 12))
        .isEqualTo(48000);
    assertThat(ByteBuffer.wrap(clean).getDouble(index(clean, "448988") + 3)).isEqualTo(180);
    assertThat(HexFormat.of().formatHex(clean)).contains("82000080ff03fffefffefffe",
        "82007880ff03fffefffefffe", "4f707573486561640102380180bb0000000000");
    assertThat(sanitizer.sanitize(clean)).isEqualTo(clean);
    clip[head + 9] = 1;
    clip[index(clip, "9f8102") + 2] = 1;
    assertThat(sanitizer.sanitize(clip)).containsSequence((byte) 0x9f, (byte) 0x81, (byte) 1);
  }

  @Test
  void rejectsInvalidAudioTracksPacketsAndTimelines() {
    final byte[] clip = VideoFixture.withAudio();
    reject(clip, "d78102", 2, 1);
    reject(clip, "838102", 2, 1);
    reject(clip, "415f4f505553", 5, 'X');
    reject(clip, "9f8102", 2, 1);
    reject(clip, "b584473b8000", 2, 0);
    reject(clip, "4f70757348656164", 8, 2);
    reject(clip, "4f70757348656164", 18, 1);
    reject(clip, "82007880", 0, 0x83);
    reject(clip, "82007880", 2, 0);
    reject(clip, "82007880", 3, 0x82);
    reject(clip, "ff03fffe", 1, 0);
    reject(clip, "ff03fffe", 1, 7);
    reject(clip, "ff03fffe", 1, 0x83);
    reject(clip, "ff03fffe", 1, 0x43);
    ByteBuffer.wrap(clip).putShort(index(clip, "82007880") + 1, (short) 29941);
    assertThrows(IOException.class, () -> new WebmRecording().sanitize(clip));
  }

  private static void reject(byte[] clip, String field, int offset, int value) {
    final byte[] invalid = clip.clone();
    invalid[index(invalid, field) + offset] = (byte) value;
    assertThrows(IOException.class, () -> new WebmRecording().sanitize(invalid));
  }

  private static int index(byte[] clip, String field) {
    final int position = HexFormat.of().formatHex(clip).indexOf(field);
    assertThat(position).isNotNegative().isEven();
    return position / 2;
  }
}

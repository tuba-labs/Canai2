package org.tubalabs.canai.app.report.video.webm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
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

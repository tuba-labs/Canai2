package org.tubalabs.canai.app.report.video.webm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class OpusPacketTest {
  @Test
  void measuresSingleAndMultiFramePacketsAt48Khz() throws IOException {
    assertThat(samples("f8fffe")).isEqualTo(960);
    assertThat(samples("f9fffefffe")).isEqualTo(1920);
    assertThat(samples("fa02fffefffe")).isEqualTo(1920);
    assertThat(samples("fb830202fffefffefffe")).isEqualTo(2880);
    assertThat(samples("fb4102fffe0000")).isEqualTo(960);
    assertThat(samples("80ff")).isEqualTo(120);
    assertThat(samples("60ff")).isEqualTo(480);
    assertThat(samples("18ff")).isEqualTo(2880);
  }

  @Test
  void rejectsTruncationUnevenLengthsNonzeroPaddingAndExcessDuration() {
    assertThrows(IOException.class, () -> samples("faFF"));
    assertThrows(IOException.class, () -> samples("f9ff"));
    assertThrows(IOException.class, () -> samples("fb4101fffe01"));
    assertThrows(IOException.class, () -> samples("1b03ffffff"));
  }

  private int samples(String hex) throws IOException {
    return OpusPacket.samples(ByteBuffer.wrap(HexFormat.of().parseHex(hex)));
  }
}

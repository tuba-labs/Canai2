package org.tubalabs.canai.app.report.video.webm;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.List;
import org.tubalabs.canai.app.report.video.webm.WebmRecording.Frame;

public final class VideoFixture {
  private VideoFixture() {
  }

  public static byte[] clip() {
    // Two solid green frames, 64 x 48.
    final byte[] green = HexFormat.of().parseHex(
        "b003009d012a4000300000070885858899848801241013ad501fc01fd01039dc0d6ae663cdc8"
            + "00fefbb02bffbf10538a4a9ffdf88bffe587e3fa93cffe562075");
    return new WebmWriter().write(64, 48, 200, List.of(
        new Frame(0, true, ByteBuffer.wrap(green)), new Frame(100, true, ByteBuffer.wrap(green))));
  }
}

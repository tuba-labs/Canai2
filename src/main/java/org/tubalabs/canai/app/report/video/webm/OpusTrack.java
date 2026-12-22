package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Only the mono/stereo mapping from OpusHead version 1, with no output gain. */
record OpusTrack(int number, int channels, int preSkip) {
  static OpusTrack read(EbmlReader reader, Ebml entry, int number) throws IOException {
    require(reader.field(entry, 0x86).matches("A_OPUS"));
    final Ebml audio = reader.field(entry, 0xe1);
    final int channels = reader.field(audio, 0x9f).number();
    final ByteBuffer rate = reader.field(audio, 0xb5).data();
    require(channels == 1 || channels == 2);
    require(rate.remaining() == 4 && rate.getFloat() == 48000
        || rate.remaining() == 8 && rate.getDouble() == 48000);
    final ByteBuffer header = reader.field(entry, 0x63a2).data();
    require(header.remaining() == 19 && header.getLong() == 0x4f70757348656164L
        && header.get() == 1 && header.get() == channels);
    header.order(ByteOrder.LITTLE_ENDIAN);
    final int preSkip = Short.toUnsignedInt(header.getShort());
    header.getInt(); // Original input rate is informational. Normalize it on export.
    require(header.getShort() == 0 && header.get() == 0);
    return new OpusTrack(number, channels, preSkip);
  }
}

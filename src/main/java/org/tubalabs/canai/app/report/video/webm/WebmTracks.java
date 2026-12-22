package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Optional;

record WebmTracks(int video, int width, int height, Optional<OpusTrack> audio) {
  static WebmTracks read(EbmlReader reader, ByteBuffer data) throws IOException {
    int video = 0;
    int width = 0;
    int height = 0;
    Optional<OpusTrack> audio = Optional.empty();
    while (data.hasRemaining()) {
      final Ebml entry = reader.next(data);
      if (entry.id() != 0xae) {
        continue;
      }
      final int number = reader.field(entry, 0xd7).number();
      require(number > 0 && number < 127);
      switch (reader.field(entry, 0x83).number()) {
        case 1 -> {
          require(video == 0 && reader.field(entry, 0x86).matches("V_VP8"));
          video = number;
          final Ebml dimensions = reader.field(entry, 0xe0);
          width = reader.field(dimensions, 0xb0).number();
          height = reader.field(dimensions, 0xba).number();
          require(width > 0 && width <= 1280 && height > 0 && height <= 720);
        }
        case 2 -> {
          require(audio.isEmpty());
          audio = Optional.of(OpusTrack.read(reader, entry, number));
        }
        default -> throw new IOException("Unsupported recording track.");
      }
    }
    require(video != 0 && (audio.isEmpty() || audio.get().number() != video));
    return new WebmTracks(video, width, height, audio);
  }
}

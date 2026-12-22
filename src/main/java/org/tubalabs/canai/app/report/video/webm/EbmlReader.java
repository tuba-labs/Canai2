package org.tubalabs.canai.app.report.video.webm;

import static org.tubalabs.canai.app.report.video.webm.Ebml.require;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Share the parsing budget across all tracks, including repeated field lookups. */
final class EbmlReader {
  private int elements;

  Ebml next(ByteBuffer data) throws IOException {
    require(++elements <= 10000);
    return Ebml.next(data);
  }

  Ebml field(Ebml parent, int id) throws IOException {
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
}

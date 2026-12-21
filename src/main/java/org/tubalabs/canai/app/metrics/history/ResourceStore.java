package org.tubalabs.canai.app.metrics.history;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.tubalabs.canai.app.metrics.history.ResourceCodec.BYTES;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

/** One fixed ring per resolution. Absolute timestamps invalidate skipped slots after downtime. */
@RequiredArgsConstructor
final class ResourceStore {
  private final Path file;
  private final Resolution resolution;

  synchronized void append(ResourceDbo sample) throws IOException {
    final long start = resolution.start(sample.first());
    final long offset = (long) resolution.slot(start) * BYTES;
    try (final FileChannel channel = FileChannel.open(file, CREATE, READ, WRITE, NOFOLLOW_LINKS)) {
      final byte[] data = read(channel, offset, BYTES);
      final ResourceDbo row = ResourceCodec.decode(data, 0, start, start + resolution.millis)
          .filter(old -> old.last() < sample.first())
          .map(old -> old.plus(sample)).orElse(sample);
      channel.position(offset);
      final ByteBuffer buffer = ByteBuffer.wrap(ResourceCodec.encode(row));
      while (buffer.hasRemaining()) {
        channel.write(buffer);
      }
    }
  }

  void visit(long from, long to, long now, Consumer<ResourceDbo> accept) throws IOException {
    final long earliest = Math.max(from, resolution.cutoff(now));
    if (earliest >= to || Files.notExists(file, NOFOLLOW_LINKS)) {
      return;
    }
    try (final FileChannel channel = FileChannel.open(file, READ, NOFOLLOW_LINKS)) {
      long start = resolution.start(earliest);
      while (start < to) {
        final int slot = resolution.slot(start);
        final int rows = (int) Math.min(Math.ceilDiv(to - start, resolution.millis),
            Math.min(512, resolution.slots - slot));
        final byte[] data = read(channel, (long) slot * BYTES, rows * BYTES);
        for (int i = 0; i < rows; i++, start += resolution.millis) {
          // Never apportion a peak or a sample count across a custom range boundary.
          ResourceCodec.decode(data, i * BYTES, start, start + resolution.millis)
              .filter(row -> row.first() >= earliest && row.last() < to).ifPresent(accept);
        }
      }
    }
  }

  private synchronized byte[] read(FileChannel channel, long offset, int length) throws IOException {
    final ByteBuffer bytes = ByteBuffer.allocate(length);
    channel.position(offset);
    while (bytes.hasRemaining() && channel.read(bytes) > 0) {
      // A short file ends in empty slots.
    }
    return bytes.array();
  }
}

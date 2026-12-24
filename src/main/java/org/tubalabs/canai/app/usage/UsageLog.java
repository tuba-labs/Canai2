package org.tubalabs.canai.app.usage;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.READ;
import static org.tubalabs.canai.app.usage.UsageFiles.JSON;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;
import org.tubalabs.canai.app.usage.UsageSummaryDbo.Position;

/** BoardUsage owns synchronization. Reopen only the tail after a checkpoint. */
final class UsageLog {
  final Path log;
  final Path summary;
  private LogStamp known;
  private Set<UUID> ids;
  private boolean terminated;
  private long parsed;

  UsageLog(Path directory, LocalDate date) {
    log = directory.resolve(date + ".jsonl");
    summary = directory.resolve(date + "_summary.json");
  }

  // Test probe for detailed reads, including recovery and partial-hour queries.
  long parsed() {
    return parsed;
  }

  void append(UsageDbo item) throws IOException {
    if (Files.notExists(log, LinkOption.NOFOLLOW_LINKS)) {
      ids = new HashSet<>();
      terminated = true;
    } else if (!LogStamp.read(log).equals(known) || ids == null) {
      final UsageSummaryDbo day = refresh(LogStamp.read(log), false);
      ids = new HashSet<>(day.seen());
      terminated = endsWithNewline();
      known = day.stamp();
    }
    if (ids.contains(item.id())) {
      return;
    }
    final byte[] data = JSON.writeValueAsBytes(item);
    final ByteBuffer buffer = ByteBuffer.allocate(data.length + 2);
    if (!terminated) {
      buffer.put((byte) '\n');
    }
    buffer.put(data).put((byte) '\n').flip();
    try (final FileChannel channel = FileChannel.open(log, CREATE, APPEND,
        LinkOption.NOFOLLOW_LINKS)) {
      while (buffer.hasRemaining()) {
        channel.write(buffer);
      }
      channel.force(false);
    }
    ids.add(item.id());
    known = LogStamp.read(log);
    terminated = true;
  }

  private boolean endsWithNewline() throws IOException {
    try (final FileChannel channel = FileChannel.open(log, READ, LinkOption.NOFOLLOW_LINKS)) {
      final ByteBuffer last = ByteBuffer.allocate(1);
      return channel.size() == 0 || channel.read(last, channel.size() - 1) == 1
          && last.get(0) == '\n';
    }
  }

  UsageSummaryDbo load() throws IOException {
    final LogStamp current = LogStamp.read(log);
    return refresh(current, true);
  }

  private UsageSummaryDbo refresh(LogStamp current, boolean publish) throws IOException {
    final UsageSummaryDbo previous = checkpoint(current);
    if (current.equals(previous.stamp())) {
      return previous;
    }
    final long offset = previous.stamp() == null ? 0 : previous.stamp().length();
    final boolean damaged = scan(previous, offset);
    final UsageSummaryDbo next = new UsageSummaryDbo(UsageSummaryDbo.VERSION, current,
        previous.hours(), previous.totals(), previous.seen(), previous.verification(),
        previous.incomplete() || damaged, boundary(current.length()));
    if (publish) {
      UsageFiles.save(summary, next);
    }
    return next;
  }

  private UsageSummaryDbo checkpoint(LogStamp stamp) {
    try {
      final UsageSummaryDbo day = UsageFiles.read(summary, UsageSummaryDbo.class);
      if (day.version() == UsageSummaryDbo.VERSION && day.stamp() != null
          && day.hours() != null && day.seen() != null && day.totals() != null
          && day.verification() != null
          && (stamp.equals(day.stamp()) || stamp.identity().equals(day.stamp().identity())
          && stamp.length() > day.stamp().length()
          && boundary(day.stamp().length()) == day.boundary())) {
        return day;
      }
    } catch (final IOException | RuntimeException invalid) {
      // Disposable cache. The log remains authoritative.
    }
    return UsageSummaryDbo.empty();
  }

  // A restart loses the in-memory append stamp. Check the old boundary before tailing the file.
  private long boundary(long offset) throws IOException {
    final ByteBuffer data = ByteBuffer.allocate((int) Math.min(offset, 512));
    try (final FileChannel file = FileChannel.open(log, READ, LinkOption.NOFOLLOW_LINKS)) {
      file.position(offset - data.capacity());
      while (data.hasRemaining()) {
        if (file.read(data) == -1) {
          throw new IOException("Changed usage log.");
        }
      }
    }
    final CRC32 crc = new CRC32();
    crc.update(data.array());
    return crc.getValue();
  }

  private boolean scan(UsageSummaryDbo day, long offset) throws IOException {
    boolean damaged = false;
    try (final FileChannel file = FileChannel.open(log, READ, LinkOption.NOFOLLOW_LINKS);
         final InputStream input = new BufferedInputStream(Channels.newInputStream(
             file.position(offset)))) {
      final ByteArrayOutputStream line = new ByteArrayOutputStream();
      for (int next; (next = input.read()) != -1; ) {
        if (next == '\n') {
          damaged |= !index(day, line, offset);
          offset += line.size() + 1;
          line.reset();
        } else {
          line.write(next);
        }
      }
      if (line.size() > 0) {
        damaged |= !index(day, line, offset);
      }
    }
    return damaged;
  }

  private boolean index(UsageSummaryDbo day, ByteArrayOutputStream line, long offset) {
    if (line.size() == 0) {
      return true;
    }
    try {
      parsed++;
      final UsageDbo item = JSON.readValue(line.toByteArray(), UsageDbo.class);
      if (item.id() == null || item.kind() == null || item.dimensions() == null
          || item.start() < 0 || item.end() < item.start()) {
        return false;
      }
      day.index(item, offset, line.size());
      return true;
    } catch (final IOException | RuntimeException invalid) {
      return false;
    }
  }

  UsageDbo read(FileChannel file, Position record) throws IOException {
    final ByteBuffer data = ByteBuffer.allocate(record.length());
    file.position(record.offset());
    while (data.hasRemaining()) {
      if (file.read(data) < 0) {
        throw new IOException("Truncated usage log.");
      }
    }
    parsed++;
    return JSON.readValue(data.array(), UsageDbo.class);
  }
}

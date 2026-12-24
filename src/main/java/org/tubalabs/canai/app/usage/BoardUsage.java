package org.tubalabs.canai.app.usage;

import static org.tubalabs.canai.app.usage.UsageSlices.HOUR;
import static org.tubalabs.canai.app.usage.UsageSlices.hour;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

/** One owner per board. A run is stored once, under its stable start date. */
@Slf4j
final class BoardUsage {
  private final Path directory;
  private final Map<LocalDate, UsageLog> logs = new HashMap<>();
  private final Path spans;
  private final Path pending;
  private boolean incomplete;

  BoardUsage(Path directory) {
    this.directory = directory;
    spans = directory.resolve("spans.json");
    pending = directory.resolve("queues.json");
  }

  synchronized UsageLog day(LocalDate day) {
    return logs.computeIfAbsent(day, date -> new UsageLog(directory, date));
  }

  private static LocalDate date(long at) {
    return Instant.ofEpochMilli(at).atZone(ZoneOffset.UTC).toLocalDate();
  }

  synchronized void record(UsageDbo item) throws IOException {
    final LocalDate start = date(item.start());
    final LocalDate end = date(item.end());
    if (end.isAfter(start)) {
      final Spans index = spans();
      if (end.toString().compareTo(index.days().getOrDefault(start.toString(), "")) > 0) {
        index.days().put(start.toString(), end.toString());
        UsageFiles.save(spans, index);
      }
    }
    day(start).append(item);
    logs.keySet().removeIf(old -> old.isBefore(start.minusDays(1)));
  }

  synchronized void transition(UsageDbo event) throws IOException {
    final Queues queues = queues();
    final UsageDbo previous = queues.tickets().remove(event.ticket());
    if (previous != null && event.start() < previous.start()) {
      return;
    }
    if (event.kind() != null) {
      queues.tickets().put(event.ticket(), event);
    } else if (previous == null) {
      return;
    }
    if (previous != null && event.start() > previous.start()) {
      final UsageDbo closed = previous.toBuilder().end(event.start()).build();
      UsageFiles.save(pending, new Queues(queues.tickets(), closed));
      record(closed);
    }
    UsageFiles.save(pending, queues);
  }

  private Queues queues() throws IOException {
    final Queues queues = Files.notExists(pending) ? new Queues(new HashMap<>(), null)
        : UsageFiles.read(pending, Queues.class);
    if (queues.closing() == null) {
      return queues;
    }
    // Replaying the same ID also covers interruption between append and receipt removal.
    record(queues.closing());
    final Queues recovered = new Queues(queues.tickets(), null);
    UsageFiles.save(pending, recovered);
    return recovered;
  }

  private Spans spans() throws IOException {
    return Files.notExists(spans) ? new Spans(new HashMap<>())
        : UsageFiles.read(spans, Spans.class);
  }

  private Set<LocalDate> sources(long from, long to) throws IOException {
    final Set<LocalDate> dates = new TreeSet<>();
    final LocalDate first = date(from);
    first.datesUntil(date(to - 1).plusDays(1)).forEach(dates::add);
    spans().days().forEach((start, end) -> {
      if (LocalDate.parse(start).isBefore(first) && !LocalDate.parse(end).isBefore(first)) {
        dates.add(LocalDate.parse(start));
      }
    });
    return dates;
  }

  UsageReport report(long from, long to, Map<String, String> filters) throws IOException {
    final UsageReport result = new UsageReport(filters);
    final Set<UUID> attempts = new HashSet<>();
    collect(from, to, result, attempts);
    // Reading case files for completed attempts need not block new usage writes.
    attempts.forEach(id -> result.tests.read(directory, id));
    return result;
  }

  private synchronized void collect(long from, long to, UsageReport result, Set<UUID> attempts)
      throws IOException {
    final Queues active = queues();
    final Set<LocalDate> period = sources(from, to);
    final UsageReader reader = new UsageReader(from, to);
    result.incomplete = !read(period, (source, summary) -> {
      result.collectTests(summary, attempts);
      return reader.read(source, summary, result::accept);
    });
    try {
      final Set<LocalDate> otherDays = logDates();
      otherDays.removeAll(period);
      result.tests.partial |= !read(otherDays, (source, summary) -> {
        result.collectTests(summary, attempts);
        return !summary.incomplete();
      });
    } catch (final IOException | RuntimeException unavailable) {
      result.tests.partial = true;
    }
    for (final UsageDbo open : active.tickets().values()) {
      if (open.start() >= to) {
        continue;
      }
      UsageSlices.split(open.toBuilder().end(to).build(), from, to)
          .forEach((time, totals) -> result.accept(time, open.dimensions(), totals, Map.of()));
    }
  }

  synchronized boolean read(long from, long to, UsageReader.Sink sink) throws IOException {
    final UsageReader reader = new UsageReader(from, to);
    return read(sources(from, to), (source, summary) -> reader.read(source, summary, sink));
  }

  @FunctionalInterface
  private interface SummaryReader {
    boolean read(UsageLog source, UsageSummaryDbo summary) throws IOException;
  }

  private boolean read(Set<LocalDate> dates, SummaryReader reader) {
    boolean complete = !incomplete && Files.notExists(directory.resolve("incomplete"));
    for (final LocalDate date : dates) {
      final UsageLog source = day(date);
      if (Files.exists(source.log)) {
        try {
          complete &= reader.read(source, source.load());
        } catch (final IOException | RuntimeException unavailable) {
          complete = false;
        }
      } else if (!Files.notExists(source.log) || !Files.notExists(source.summary)) {
        complete = false;
      }
    }
    return complete;
  }

  synchronized List<UsageDbo> details(long from, long to, Map<String, String> filters)
      throws IOException {
    final List<UsageDbo> result = new ArrayList<>();
    final UsageReader reader = new UsageReader(from, Math.min(hour(from) + HOUR, to));
    final UsageReport report = new UsageReport(filters);
    for (final LocalDate date : sources(from, to)) {
      final UsageLog source = day(date);
      if (Files.exists(source.log)) {
        reader.details(source, report, result);
      }
    }
    return result;
  }

  private Set<LocalDate> logDates() throws IOException {
    try (final Stream<Path> files = Files.list(directory)) {
      return new HashSet<>(files.map(path -> path.getFileName().toString())
          .filter(name -> name.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}\\.jsonl"))
          .map(name -> LocalDate.parse(name.substring(0, 10))).toList());
    }
  }

  void maintain() throws IOException {
    for (final LocalDate date : logDates()) {
      synchronized (this) {
        day(date).load();
      }
    }
  }

  synchronized void missed() {
    incomplete = true;
    try {
      Files.writeString(directory.resolve("incomplete"), "");
    } catch (final IOException | RuntimeException error) {
      log.warn("Cannot persist usage coverage warning.");
    }
  }

  private record Spans(Map<String, String> days) {
  }

  private record Queues(Map<String, UsageDbo> tickets, UsageDbo closing) {
  }
}

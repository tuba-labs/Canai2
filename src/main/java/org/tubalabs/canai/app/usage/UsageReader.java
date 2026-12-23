package org.tubalabs.canai.app.usage;

import static org.tubalabs.canai.app.usage.UsageSlices.HOUR;
import static org.tubalabs.canai.app.usage.UsageSlices.hour;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.usage.UsageSummaryDbo.Hour;
import org.tubalabs.canai.app.usage.UsageSummaryDbo.Position;

@RequiredArgsConstructor
final class UsageReader {
  private final long from;
  private final long to;

  @FunctionalInterface
  interface Sink {
    void accept(long hour, Dimensions dimensions, UsageTotals totals, Map<UUID, DreamUsage> dreams);
  }

  boolean read(UsageLog source, Sink report) throws IOException {
    final UsageSummaryDbo summary = source.load();
    for (final Map.Entry<Long, Hour> entry : summary.hours().entrySet()) {
      final long time = entry.getKey();
      if (time >= to || time + HOUR <= from) {
        continue;
      }
      if (time >= from && time + HOUR <= to) {
        entry.getValue().groups().forEach(row -> report.accept(time, row.dimensions(),
            row.totals(), row.dreams()));
      } else {
        partial(source, time, entry.getValue(), (item, slice) ->
            report.accept(time, item.dimensions(), slice, DreamUsage.slice(item, slice)));
      }
    }
    return !summary.incomplete();
  }

  void details(UsageLog source, UsageReport report, List<UsageDbo> result) throws IOException {
    final Hour bucket = source.load().hours().get(hour(from));
    if (bucket != null) {
      partial(source, hour(from), bucket, (item, slice) -> {
        if (item.kind() == UsageDbo.Kind.ATTEMPT && report.matches(item.dimensions())) {
          result.add(item);
        }
      });
    }
  }

  private void partial(UsageLog source, long time, Hour bucket,
      BiConsumer<UsageDbo, UsageTotals> accept) throws IOException {
    try (final FileChannel file = FileChannel.open(source.log, StandardOpenOption.READ,
        LinkOption.NOFOLLOW_LINKS)) {
      for (final Position position : bucket.records()) {
        final UsageDbo item = source.read(file, position);
        final UsageTotals slice = UsageSlices.split(item, Math.max(time, from),
            Math.min(time + HOUR, to)).get(time);
        if (slice != null) {
          accept.accept(item, slice);
        }
      }
    }
  }
}

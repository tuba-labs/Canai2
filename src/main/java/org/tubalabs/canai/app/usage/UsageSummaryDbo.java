package org.tubalabs.canai.app.usage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Source-day rollup. Earlier runs may deliver samples for later UTC dates. */
record UsageSummaryDbo(int version, LogStamp stamp, Map<Long, Hour> hours, UsageTotals totals,
                       Set<UUID> seen, boolean incomplete, long boundary) {
  static final int VERSION = 2;

  static UsageSummaryDbo empty() {
    return new UsageSummaryDbo(VERSION, null, new HashMap<>(), new UsageTotals(),
        new HashSet<>(), false, 0);
  }

  void index(UsageDbo item, long offset, int length) {
    if (!seen.add(item.id())) {
      return;
    }
    UsageSlices.split(item, Long.MIN_VALUE, Long.MAX_VALUE).forEach((time, part) -> {
      final Hour hour = hours.computeIfAbsent(time,
          key -> new Hour(new ArrayList<>(), new ArrayList<>()));
      final Group group = hour.groups().stream()
          .filter(row -> row.dimensions().equals(item.dimensions())).findFirst()
          .orElseGet(() -> {
            final Group created = new Group(item.dimensions(), new UsageTotals(), new HashMap<>());
            hour.groups().add(created);
            return created;
          });
      group.totals().include(part);
      group.dreams().putAll(DreamUsage.slice(item, part));
      totals.include(part);
      hour.records().add(new Position(offset, length));
    });
  }

  record Position(long offset, int length) {
  }

  record Group(Dimensions dimensions, UsageTotals totals, Map<UUID, DreamUsage> dreams) {
  }

  record Hour(List<Group> groups, List<Position> records) {
  }
}

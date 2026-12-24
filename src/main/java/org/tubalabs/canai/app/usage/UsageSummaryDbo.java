package org.tubalabs.canai.app.usage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Source-day rollup. Earlier runs may deliver samples for later UTC dates. */
record UsageSummaryDbo(int version, LogStamp stamp, Map<Long, Hour> hours, UsageTotals totals,
                       Set<UUID> seen, Map<UUID, Verification> verification,
                       boolean incomplete, long boundary) {
  static final int VERSION = 3;
  private static final Set<String> TEST_WORK = Arrays.stream(PromptType.values())
      .filter(PromptType::reportsTestTimings).map(PromptType::name)
      .collect(Collectors.toUnmodifiableSet());

  record Verification(long start, long end, Dimensions dimensions) {
  }

  static UsageSummaryDbo empty() {
    return new UsageSummaryDbo(VERSION, null, new HashMap<>(), new UsageTotals(),
        new HashSet<>(), new HashMap<>(), false, 0);
  }

  void index(UsageDbo item, long offset, int length) {
    if (!seen.add(item.id())) {
      return;
    }
    if (item.kind() == UsageDbo.Kind.ATTEMPT && item.ticket() != null
        && TEST_WORK.contains(item.dimensions().work())) {
      verification.put(item.id(), new Verification(item.start(), item.end(), item.dimensions()));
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

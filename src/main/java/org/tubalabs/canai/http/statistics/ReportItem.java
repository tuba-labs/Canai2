package org.tubalabs.canai.http.statistics;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public record ReportItem(String id, String title, List<String> categories, List<ReportRun> runs,
                         long elapsed, long active, OffsetDateTime created,
                         Optional<OffsetDateTime> end) {
}

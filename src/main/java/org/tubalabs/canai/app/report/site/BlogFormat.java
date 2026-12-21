package org.tubalabs.canai.app.report.site;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Locale;
import java.util.OptionalLong;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;

/** Formatting shared by the static views. */
public final class BlogFormat {
  private static final DateTimeFormatter DATE = DateTimeFormatter
      .ofPattern("d MMM uuuu · HH:mm 'UTC'", Locale.ENGLISH).withZone(ZoneOffset.UTC);

  public String date(TemporalAccessor at) {
    return DATE.format(at);
  }

  public String status(Status value) {
    return switch (value) {
      case TESTING -> "In testing";
      case RESUBMITTED -> "Resubmitted for testing";
      case APPROVED -> "Approved";
      case READY -> "Approved · Ready for history";
      case ARCHIVED -> "Approved · In history";
      case REJECTED -> "Rejected";
      case CORRECTION -> "Sent back for correction";
      case REVERT_PENDING -> "Revert pending";
      case WITHDRAWN -> "Withdrawn";
    };
  }

  public String label(Enum<?> value) {
    final String name = value.name().replace('_', ' ').toLowerCase(Locale.ROOT);
    return Character.toUpperCase(name.charAt(0)) + name.substring(1);
  }

  public String optional(OptionalLong value) {
    return value.isPresent() ? time(value.getAsLong()) : "Unavailable";
  }

  public String time(long ms) {
    if (ms < 1000) {
      return ms + " ms";
    }
    return ms < 60000 ? String.format(Locale.ROOT, "%.1f s", ms / 1000.0)
        : ms / 60000 + " min " + ms / 1000 % 60 + " s";
  }
}

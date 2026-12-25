package org.tubalabs.canai.app.settings;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import org.tubalabs.canai.board.InvalidSetting;

/** Local opt-in. A checkout must never enable unattended agent runs or approvals. */
public record DreamSettingsDbo(String repository, boolean enabled, String start, String end,
                               boolean autoApprove, DreamApprovalDbo approval,
                               DreamJobsDbo jobs) {
  public DreamSettingsDbo(String repository, boolean enabled, String start, String end,
      boolean autoApprove, DreamApprovalDbo approval) {
    this(repository, enabled, start, end, autoApprove, approval, DreamJobsDbo.DEFAULT);
  }

  public DreamSettingsDbo(String repository, boolean enabled, String start, String end,
      boolean autoApprove) {
    this(repository, enabled, start, end, autoApprove, null);
  }

  public DreamSettingsDbo {
    if (jobs == null) {
      jobs = DreamJobsDbo.DEFAULT;
    }
    if (enabled && jobs.empty()) {
      throw new InvalidSetting("scheduledJobs", "Choose at least one scheduled job.");
    }
    if (approval == null) {
      // A legacy opt-in did not authorize automatic Product creation or deletion.
      approval = new DreamApprovalDbo(false, autoApprove, false);
    }
    autoApprove = approval.products() || approval.lessons() || approval.deletions();
    if (!valid(start)) {
      throw new InvalidSetting("start", "Choose two different times in HH:mm format.");
    }
    if (!valid(end) || start.equals(end)) {
      throw new InvalidSetting("end", "Choose two different times in HH:mm format.");
    }
  }

  private static boolean valid(String time) {
    return time != null && time.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]");
  }

  public boolean open(ZonedDateTime now) {
    final LocalTime time = now.toLocalTime();
    final boolean afterStart = !time.isBefore(LocalTime.parse(start));
    final boolean beforeEnd = time.isBefore(LocalTime.parse(end));
    return enabled
        && (start.compareTo(end) < 0 ? afterStart && beforeEnd : afterStart || beforeEnd);
  }
}

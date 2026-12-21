package org.tubalabs.canai.app.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.report.ReportPublished;
import org.tubalabs.canai.app.report.ReportPublished.Type;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.Notification.Event;

class BlogAnnouncementsTest {
  @Test
  void distinguishesMilestonesFromRoutineChangesAndPendingWithdrawal() {
    assertThat(change(null, Status.TESTING, 1)).contains(Event.PUBLICATION);
    assertThat(change(null, Status.REJECTED, 1))
        .containsExactly(Event.PUBLICATION, Event.REJECTION);
    assertThat(change(Status.CORRECTION, Status.APPROVED, 2))
        .containsExactly(Event.RESUBMISSION, Event.APPROVAL);
    assertThat(change(Status.TESTING, Status.TESTING, 1)).isEmpty();
    assertThat(change(Status.TESTING, Status.APPROVED, 1)).contains(Event.APPROVAL);
    assertThat(change(Status.TESTING, Status.READY, 1)).contains(Event.APPROVAL);
    assertThat(change(Status.APPROVED, Status.READY, 1)).isEmpty();
    assertThat(change(Status.READY, Status.ARCHIVED, 1)).isEmpty();
    assertThat(change(Status.TESTING, Status.REJECTED, 1)).contains(Event.REJECTION);
    assertThat(change(Status.REJECTED, Status.REJECTED, 1)).isEmpty();
    assertThat(change(Status.REJECTED, Status.CORRECTION, 1)).isEmpty();
    assertThat(change(Status.CORRECTION, Status.RESUBMITTED, 2)).contains(Event.RESUBMISSION);
    assertThat(change(Status.REJECTED, Status.RESUBMITTED, 1)).isEmpty();
    assertThat(change(Status.REJECTED, Status.REVERT_PENDING, 1)).isEmpty();
    assertThat(change(null, Status.REVERT_PENDING, 1)).isEmpty();
    assertThat(change(Status.REVERT_PENDING, Status.WITHDRAWN, 1)).contains(Event.WITHDRAWAL);
    assertThat(change(Status.WITHDRAWN, Status.WITHDRAWN, 1)).isEmpty();
  }

  private List<Event> change(Status before, Status after, int iteration) {
    return BlogAnnouncements.changes(new ReportPublished(
        before == null ? Type.PUBLISHED : Type.REPUBLISHED, "team",
        new TicketId("CA-261219-ABC234"), URI.create("https://team.github.io/post.html"),
        2, iteration, after, OffsetDateTime.now(), "Title", "Excerpt",
        Optional.empty(), Optional.ofNullable(before), 1, Optional.empty()));
  }
}

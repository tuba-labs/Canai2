package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Status;

class RestartNoticeTest {
  @Test
  void countsMessagesOnEachBoardAndDropsOnlyCompletedWork() {
    final RestartAdmission admission = new RestartAdmission();
    final BoardBaseDbo atlas = BoardBaseDbo.builder().id("a").name("Atlas").build();
    final BoardBaseDbo north = BoardBaseDbo.builder().id("n").name("North Star").build();
    try (final Permit pricing = admission.interactive(Operation.PRICING);
         final Permit first = admission.interactive(Operation.INVESTIGATION, north)) {
      try (final Permit second = admission.interactive(Operation.INVESTIGATION, atlas);
           final Permit third = admission.interactive(Operation.INVESTIGATION, north)) {
        admission.request();
        final Status status = admission.status();
        assertThat(status.operations()).containsEntry(Operation.INVESTIGATION, 3);
        assertThat(RestartNotice.from(status).detail()).isEqualTo(
            "Finishing 1 investigation message on Atlas, 2 investigation messages on North Star, "
                + "1 pricing suggestion. New AI requests are paused. "
                + "New tickets will start after restart.");
      }
      assertThat(RestartNotice.from(admission.status()).detail())
          .startsWith("Finishing 1 investigation message on North Star, 1 pricing suggestion.");
    }
    assertThat(RestartNotice.from(admission.status()).heading()).isEqualTo("Canai is restarting");
  }

  @Test
  void distinguishesBoardsWithTheSameDisplayName() {
    final RestartAdmission admission = new RestartAdmission();
    final BoardBaseDbo board = BoardBaseDbo.builder().id("east").name("Atlas").build();
    try (final Permit east = admission.interactive(Operation.INVESTIGATION, board);
         final Permit west = admission.interactive(Operation.INVESTIGATION,
             board.toBuilder().id("west").build())) {
      admission.request();
      assertThat(RestartNotice.from(admission.status()).detail()).startsWith(
          "Finishing 1 investigation message on Atlas (east), "
              + "1 investigation message on Atlas (west).");
    }
  }
}

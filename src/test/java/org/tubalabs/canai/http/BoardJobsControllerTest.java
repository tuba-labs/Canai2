package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.Assessment;
import org.tubalabs.canai.app.compatibility.InstructionReview;
import org.tubalabs.canai.app.compatibility.InstructionReview.Inputs;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.compatibility.ReviewedPublication;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.BoardJobs;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.GitDocuments.Snapshot;

class BoardJobsControllerTest {
  @Test
  void runNowAndMigrationHaveSeparateRequestsAndOnlyApprovalPublishes() throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("shop", "Shop", "git", null);
    final BoardBaseService boards = mock(BoardBaseService.class);
    final BoardJobs jobs = mock(BoardJobs.class);
    final InstructionReview review = mock(InstructionReview.class);
    final ReviewedPublication publication = mock(ReviewedPublication.class);
    final BoardJobsController controller = new BoardJobsController(boards, jobs,
        mock(BoardSettingsManager.class), review, publication);
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();
    when(boards.find(board.id())).thenReturn(Optional.of(board));
    final Result current = Result.builder().id(UUID.randomUUID()).reused(true)
        .inputs(new Inputs(board, "test", null, Map.of())).build();
    final Assessment.Section rule = new Assessment.Section("Shop.md", "Pay once.",
        Assessment.Kind.PRODUCT, "Rule", "", "Payment", "Shop");
    final Result migration = current.toBuilder().id(UUID.randomUUID()).reused(false)
        .source(new Snapshot("a".repeat(40), Map.of(rule.file(), rule.excerpt()), Map.of()))
        .assessment(new Assessment(true, false, "Rules", List.of("Shop.md"), List.of(),
            List.of(rule))).build();
    when(review.latest(board)).thenReturn(current);
    when(review.migrate(board, current.id())).thenReturn(migration);
    controller.start(board.id(), BoardJob.COMPATIBILITY, session, token);
    verify(jobs).start(board, BoardJob.COMPATIBILITY, true);
    verifyNoInteractions(review, publication);
    controller.migrate(board.id(), current.id(), token, session, redirect);
    verify(review).migrate(board, current.id());
    for (final boolean approve : List.of(false, true)) {
      final String preview = controller.preview(board.id(), current.id(), token, migration.id(),
          Set.of(0), session, redirect);
      final UUID key = UUID.fromString(preview.substring(preview.lastIndexOf('/') + 1));
      verifyNoInteractions(publication);
      controller.decide(board.id(), key, session, token, approve, redirect);
      assertThatThrownBy(() -> controller.decide(board.id(), key, session, token, true, redirect))
          .isInstanceOf(ResponseStatusException.class);
    }
    verify(publication).publish(eq(board), any());
  }
}

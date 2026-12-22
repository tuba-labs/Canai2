package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;

class DreamInvestigationTest {
  private final DreamRunDbo run = new DreamRunDbo(UUID.randomUUID(), Instant.now(), "testing",
      "", "history", "", "knowledge", "scope", "examined", false);
  private final UUID target = UUID.randomUUID();

  @Test
  void regressionChecksImplementationAgainstTheApprovedEntry() {
    final DreamFinding finding = new DreamFinding(Action.REGRESSION, Kind.PRODUCT,
        Optional.of(target), Optional.empty(), "Lost filters", "", "", "src/Board.java",
        "Refresh clears selections", "Conflicts with the approved behaviour");
    final DreamReviewDbo review = new DreamReviewDbo(run.id(), UUID.randomUUID(), finding,
        State.REGRESSION, Optional.empty(), "Retain filters", "revision", "", "");

    assertThat(new DreamInvestigation(run, review).snapshot().evidence())
        .contains("approved requirement", finding.summary(), target.toString(), review.previous())
        .doesNotContain("accept this proposal", "Proposed text");
  }

  @Test
  void includesBothSidesOfLargeConsolidationsWithoutImportingAttachmentReferences() {
    final UUID keep = UUID.randomUUID();
    final DreamFinding finding = new DreamFinding(Action.CONSOLIDATE, Kind.LESSON,
        Optional.of(target), Optional.of(keep), "Duplicate guidance", "", "", "CA-261218-ABC234",
        "See ${attachment:" + UUID.randomUUID() + "}", "Avoid duplication");
    final String text = "x".repeat(60000);
    final DreamReviewDbo review = new DreamReviewDbo(run.id(), UUID.randomUUID(), finding,
        State.PENDING, Optional.empty(), "First " + text, "old", "Second " + text, "retained");

    assertThat(new DreamInvestigation(run, review).snapshot().evidence())
        .hasSizeLessThanOrEqualTo(100000)
        .containsSubsequence(target.toString(), "First", "[Excerpt only]", keep.toString(), "Second")
        .doesNotContain("${attachment:");
  }
}

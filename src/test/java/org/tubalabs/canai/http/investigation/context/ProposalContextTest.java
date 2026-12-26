package org.tubalabs.canai.http.investigation.context;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Role;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.EntryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;

class ProposalContextTest {
  private final UUID id = UUID.randomUUID();

  @Test
  void comparesReplacementAgainstTheReviewedLesson() throws Exception {
    final String body = "  Measure before rendering.\r\n\n\tCompare both edges.  ";
    assertThat(snapshot(new KnowledgeChange.Update(id, "Sizing", body, "Layout", List.of(),
        List.of()))).containsSubsequence("Lesson", "Saved entry", "Scaling", "Maps",
            "Check the edges.", "Original proposal", "Layout", "Sizing", body);
  }

  @Test
  void separatesLessonRemovalFromTheSavedText() throws Exception {
    assertThat(snapshot(new KnowledgeChange.Remove(id, "Scaling changed.", "No canvas.",
        "Renderer tests."))).containsSubsequence("Saved entry", "Check the edges.",
            "Original proposal", "Change: Scaling changed.", "Reason: No canvas.",
            "Evidence: Renderer tests.").containsOnlyOnce("Check the edges.");
  }

  private String snapshot(KnowledgeChange change) throws Exception {
    final AuditEntry saved = new AuditEntry(id, Role.LESSON, "Maps", "Scaling",
        "Check the edges.", "revision", false);
    final EntryProposal entry = new EntryProposal("map.md", Optional.of(UUID.randomUUID()),
        Optional.of(saved), change, false);
    final MemorySuggestionDbo item = new MemorySuggestionDbo(UUID.randomUUID(), 1,
        Optional.empty(), entry, Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), id, true, Optional.empty());
    final MemoryReview review = new MemoryReview(item, Optional.empty(), CategoryAliases.NONE);
    return ProposalContext.read(new ProposalContext(null, "", false, false, "").snapshot(review));
  }
}

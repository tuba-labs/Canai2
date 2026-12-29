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
  void comparesTheUnsavedProductResultWithBothSources() throws Exception {
    final KnowledgeChange.Update update = new KnowledgeChange.Update(id, "Sizing",
        "Fit the window.", "Layout", List.of(), List.of());
    final ProposalContext draft = new ProposalContext(MemoryReview.Mode.REPLACE,
        "Keep all edges visible.\r\n\r\nScale to fit.", false, false, "");
    assertThat(snapshot(update, Role.PRODUCT, draft)).containsSubsequence("Product knowledge",
        "Saved entry", "Check the edges.", "Original proposal", update.content(),
        "Edited draft (manual edit)", "Layout", "Keep all edges visible.\n\nScale to fit.");
  }

  @Test
  void separatesLessonRemovalFromTheSavedText() throws Exception {
    assertThat(snapshot(new KnowledgeChange.Remove(id, "Scaling changed.", "No canvas.",
        "Renderer tests."))).containsSubsequence("Saved entry", "Check the edges.",
            "Original proposal", "Change: Scaling changed.", "Reason: No canvas.",
            "Evidence: Renderer tests.").containsOnlyOnce("Check the edges.");
  }

  private String snapshot(KnowledgeChange change) throws Exception {
    return snapshot(change, Role.LESSON, new ProposalContext(null, "", false, false, ""));
  }

  private String snapshot(KnowledgeChange change, Role role, ProposalContext context)
      throws Exception {
    final AuditEntry saved = new AuditEntry(id, role, "Maps", "Scaling",
        "Check the edges.", "revision", false);
    final EntryProposal entry = new EntryProposal("map.md", Optional.of(UUID.randomUUID()),
        Optional.of(saved), change, false);
    final MemorySuggestionDbo item = new MemorySuggestionDbo(UUID.randomUUID(), 1,
        Optional.empty(), entry, Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty(), id, role == Role.LESSON, Optional.empty());
    final MemoryReview review = new MemoryReview(item, Optional.empty(), CategoryAliases.NONE);
    return ProposalContext.read(context.snapshot(review));
  }
}

package org.tubalabs.canai.http.investigation.context;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.List;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.memories.EntryProposal;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReview.Mode;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;

/** JSON preserves the original line endings across HTML parsing and multipart submission. */
public record ProposalContext(Mode draftMode, String draftText, boolean rewrite,
                              boolean applyCategories, String draftCategory) {
  private static final JsonMapper JSON = new JsonMapper();

  public ProposalContext {
    draftText = draftText == null ? "" : draftText.replace("\r\n", "\n");
    draftCategory = draftCategory == null || draftCategory.isEmpty()
        ? "" : MemoryCategoryName.require(draftCategory);
  }

  public String snapshot(MemoryReview review) throws JsonProcessingException {
    final MemorySuggestionDbo item = review.suggestion();
    final MemoryProposal proposal = item.proposal();
    final StringBuilder text = new StringBuilder("Pending ")
        .append(item.lesson() ? "Lesson" : "Product knowledge").append(" proposal\n");
    item.ticket().ifPresent(id -> text.append("Originating ticket: ").append(id).append('\n'));
    if (proposal instanceof EntryProposal entry) {
      text.append("Operation: ").append(entry.operation()).append('\n');
      entry.original().ifPresent(saved -> appendSaved(text, saved.summary(), saved.category(),
          saved.body()));
    } else {
      text.append("Operation: ").append(proposal instanceof MemoryProposal.Update
          ? "update" : "create").append('\n');
      review.saved().ifPresent(saved -> appendSaved(text, saved.memorySummary(),
          String.join(", ", saved.category()), saved.memory()));
    }
    appendOriginal(text, review);
    item.evidence().ifPresent(evidence -> text.append("\n\nEvidence: ").append(evidence.quote())
        .append("\nSource: ").append(evidence.source()).append("\nJustification: ")
        .append(evidence.justification()));
    item.publication().ifPresent(value -> text.append("\n\nReviewed draft\n")
        .append(value.result().memory()));
    if (draftMode != null && (rewrite || applyCategories || !draftCategory.isEmpty()
        || draftMode == Mode.MERGE
        || draftMode == Mode.APPEND
        || !draftText.equals(proposal.content().replace("\r\n", "\n")))) {
      final String label = switch (draftMode) {
        case MERGE -> "manual merge";
        case APPEND -> "append";
        case NEW, REPLACE -> "manual edit";
      };
      text.append("\n\nEdited draft (").append(rewrite ? "AI rewrite" : label)
          .append(")\nCategory: ").append(draftCategory.isEmpty()
              ? String.join(", ", review.categories(applyCategories)) : draftCategory)
          .append('\n').append(draftText);
    }
    return JSON.writeValueAsString(EvidenceText.withoutCredentials(text.toString()));
  }

  private static void appendOriginal(StringBuilder text, MemoryReview review) {
    final MemorySuggestionDbo item = review.suggestion();
    final MemoryProposal proposal = item.proposal();
    text.append("\nOriginal proposal\n");
    final List<String> categories = proposal instanceof MemoryProposal.Create create
        ? review.aliases().selection(create.categories()) : review.categories(true);
    text.append("Category: ").append(String.join(", ", categories)).append('\n');
    if (proposal instanceof EntryProposal entry
        && entry.change() instanceof KnowledgeChange.Remove removal) {
      text.append("Change: ").append(removal.change()).append("\nReason: ")
          .append(removal.reason()).append("\nEvidence: ").append(removal.evidence());
    } else {
      if (proposal instanceof EntryProposal entry) {
        text.append("Summary: ").append(entry.summary()).append('\n');
      } else {
        item.summary().ifPresent(value -> text.append("Summary: ").append(value).append('\n'));
      }
      text.append(proposal.content());
    }
  }

  private static void appendSaved(StringBuilder text, String summary, String category,
      String body) {
    text.append("\nSaved entry\nSummary: ").append(summary).append("\nCategory: ")
        .append(category).append('\n').append(body).append('\n');
  }

  static String read(String input) {
    try {
      final String text = JSON.readValue(input, String.class);
      if (text == null || text.isBlank()) {
        throw ContextSelection.unavailable();
      }
      return text;
    } catch (final JsonProcessingException invalid) {
      throw new IllegalArgumentException("Reopen the proposal investigation.", invalid);
    }
  }
}

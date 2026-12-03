package org.tubalabs.canai.integration.ai.prompts;

import java.util.List;
import lombok.NonNull;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;

/** The subjects accepted by board prompts. Only a saved ticket has persisted history. */
public sealed interface PromptInput {
  record Saved(@NonNull TicketId id, @NonNull PromptWork operation) implements PromptInput {
    public Saved(TicketId id) {
      this(id, PromptWork.empty());
    }
  }

  record Draft(@NonNull TicketDraft ticket, List<String> categories, List<String> testableGoals,
               List<String> attachments, boolean editing) implements PromptInput {
    public Draft(TicketDraft ticket, List<String> categories, List<String> testableGoals) {
      this(ticket, categories, testableGoals, List.of(), false);
    }

    public Draft {
      if (ticket.candidateId().isEmpty()) {
        throw new IllegalArgumentException("Prepare the rewrite draft with a candidate ticket ID.");
      }
      categories = categories.stream().map(MemoryCategoryName::require).toList();
      testableGoals = List.copyOf(testableGoals);
      attachments = List.copyOf(attachments);
    }
  }

  record Category(String categoryText) implements PromptInput {
    public Category {
      MemoryCategoryName.require(categoryText);
    }
  }
}

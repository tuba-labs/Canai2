package org.tubalabs.canai.integration.ai.prompts;

import java.util.List;
import java.util.Optional;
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

  record Repair(@NonNull String blocker) implements PromptInput {
  }

  record Advice(@NonNull String blocker, @NonNull String message) implements PromptInput {
  }

  record Investigation(String branch, String commit, Optional<String> previous,
                       List<File> files, String message, boolean yoloEnabled,
                       boolean sequential) implements PromptInput {
    public Investigation(String branch, String commit, Optional<String> previous,
        List<File> files, String message, boolean yoloEnabled) {
      this(branch, commit, previous, files, message, yoloEnabled, false);
    }

    public Investigation(String branch, String commit, Optional<String> previous,
        List<File> files, String message) {
      this(branch, commit, previous, files, message, false);
    }

    public Investigation {
      files = List.copyOf(files);
    }

    public record File(String id, String name, String path) {
    }
  }

  record Dream(@NonNull String evidence, boolean discovery) implements PromptInput {
    public Dream(String evidence) {
      this(evidence, false);
    }
  }

  record Audit(@NonNull String entries, int maxFactCharacters) implements PromptInput {
  }

  record Fact(String entryText, int maxFactCharacters) implements PromptInput {
  }

  record Summary(@NonNull String entry, int maximum) implements PromptInput {
  }

  record Classification(@NonNull TicketId id, boolean implementation, List<String> categories)
      implements PromptInput {
    public Classification {
      categories = List.copyOf(categories);
    }
  }

  record Discovery(@NonNull String evidence) implements PromptInput {
  }

  record Instructions(@NonNull String context) implements PromptInput {
  }

  record Category(String categoryText) implements PromptInput {
    public Category {
      MemoryCategoryName.require(categoryText);
    }
  }
}

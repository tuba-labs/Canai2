package org.tubalabs.canai.integration.ai.prompts.contract;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.tools.PortableFilename;

/** A validated operation result. Suggestions are returned to the caller for review. */
public sealed interface PromptReply {
  record Rewrite(String title, String text, PromptEngineChoice designEngine,
                 PromptEngineChoice implementationEngine, List<String> categories,
                 List<String> proposedTestableGoals)
      implements PromptReply {
    public Rewrite {
      TicketFields.title(title);
      categories = categoryNames(categories);
      proposedTestableGoals = proposedTestableGoals == null ? List.of()
          : List.copyOf(proposedTestableGoals);
    }
  }

  record Category(Optional<String> existingCategory) implements PromptReply {
  }

  record Design(String outcome, String designDocument) implements PromptReply {
  }

  record Questions(String outcome, List<String> questions, String progress) implements PromptReply {
    public Questions {
      questions = List.copyOf(questions);
    }
  }

  record Implementation(String outcome, String summary, List<MemoryProposal> proposedMemories,
                        List<String> proposedTestableGoals) implements PromptReply {
    public Implementation {
      proposedMemories = List.copyOf(proposedMemories);
      proposedTestableGoals = List.copyOf(proposedTestableGoals);
    }
  }

  record MemoryProposal(String filename, List<String> categories, String content) {
    public MemoryProposal {
      if (!PortableFilename.valid(filename)) {
        throw new IllegalArgumentException("Invalid proposed memory filename.");
      }
      categories = categoryNames(categories);
    }
  }

  record GitChange(String outcome, String summary, List<String> commits) implements PromptReply {
    public GitChange {
      commits = List.copyOf(commits);
    }
  }

  record Failure(String outcome, String reason, String progress) implements PromptReply {
  }

  private static List<String> categoryNames(List<String> names) {
    final List<String> valid = names.stream().map(MemoryCategoryName::require).toList();
    if (valid.stream().map(MemoryCategoryName::key).distinct().count() != valid.size()) {
      throw new IllegalArgumentException("Duplicate category names.");
    }
    return valid;
  }
}

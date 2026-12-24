package org.tubalabs.canai.app.prompts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.categories.CategoryScan;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Discovery;

/** Shared manual and Dreaming entry point. The only output is a queue for human review. */
@Service
@RequiredArgsConstructor
public class CategoryDiscovery {
  private final TextOnlyDesign design;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final RestartAdmission admission;

  public int discover(BoardBaseDbo board) throws IOException {
    memories.requireEnabled(board);
    try (final RestartAdmission.Permit permit = admission.interactive(
        RestartAdmission.Operation.CATEGORY_DISCOVERY, board)) {
      final CategoryConsolidation queue = new CategoryConsolidation(tickets.forBoard(board),
          memories.forBoard(board));
      final CategoryScan scan = queue.scan();
      if (scan.categories().size() < 2) {
        return 0;
      }
      final Discovery reply = (Discovery) design.run(board, PromptType.CATEGORY_DISCOVERY,
          new PromptInput.Discovery(scan.promptEvidence()));
      final List<CategoryReview> suggestions = new ArrayList<>();
      for (final Discovery.Equivalent item : reply.proposals()) {
        suggestions.add(scan.propose(item.recommended(), item.other(), item.reason()));
      }
      memories.requireEnabled(board);
      return queue.suggest(suggestions);
    }
  }
}

package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.BoardSkills;

@Service
@RequiredArgsConstructor
public class BoardCaches {
  private final BoardTicketMaintenance maintenance;
  private final BoardMemoryManager memories;
  private final BoardSkills skills;
  private final InvestigationManager investigations;
  private final BoardProblemCache problems;
  private final BoardMcpStatus mcp;

  /** Expire one cache using the same key as its lifetime setting. */
  public void empty(BoardBaseDbo board, String key) throws IOException {
    switch (key) {
      case "tickets" -> maintenance.reloadTickets(board);
      case "knowledge" -> memories.forBoard(board).refreshProducts();
      case "lessons" -> memories.forBoard(board).refreshCategories();
      case "reviews" -> memories.suggestionsForBoard(board).refreshReviews();
      case "skills" -> skills.invalidate(board);
      case "investigations" -> investigations.clearSummaries(board);
      case "problems" -> problems.invalidate(board);
      case "backgroundStatus" -> {
        mcp.invalidate(board);
        maintenance.clearCoverage(board);
      }
      default -> throw new IllegalArgumentException("Unknown board cache.");
    }
  }
}

package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.report.ReportCapture;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

@Service
@RequiredArgsConstructor
public class BoardTicketManager {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final TicketIdGenerator ids;
  private final BoardSettingsManager settings;
  private final TicketDocuments documents;
  private final ModelPricingService pricing;
  private final OperationalAlerts alerts;
  private final Map<Path, TicketGitRepoStorage> stores = new HashMap<>();

  @EventListener(OwnershipAcquired.class)
  synchronized void discardStores() {
    stores.clear();
  }

  public synchronized TicketGitRepoStorage forBoard(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.boardCheckoutDirectory(board);
    final TicketGitRepoStorage existing = stores.get(checkout);
    if (existing != null) {
      return existing;
    }
    new BoardDataImport(boards.sourceCheckoutDirectory(board), checkout).tickets();
    final TicketGitRepoStorage opened = new TicketGitRepoStorage(checkout, ids, Clock.systemUTC(),
        () -> settings.loadTicketDefaults(board), documents, (requested, actual, usage) ->
            new TicketCostEstimator(pricing).estimate(requested, actual, usage));
    opened.onTestingChange(new ReportCapture(board, settings, opened));
    opened.onWorkflowChange(change -> alerts.ticket(board, opened, change));
    memories.suggestionsForBoard(board).recover(opened);
    stores.put(checkout, opened);
    return opened;
  }

  /** Call after Git has changed the board data checkout. */
  public void refresh(BoardBaseDbo board) throws IOException {
    forBoard(board).refresh();
    memories.forBoard(board).refresh();
  }

}

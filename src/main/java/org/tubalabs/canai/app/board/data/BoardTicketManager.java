package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.report.ReportCapture;
import org.tubalabs.canai.app.report.ReportReady;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.usage.QueueChange;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardTicketManager {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final TicketIdGenerator ids;
  private final BoardSettingsManager settings;
  private final TicketDocuments documents;
  private final ModelPricingService pricing;
  private final OperationalAlerts alerts;
  private final ApplicationEventPublisher events;
  private final Map<Path, TicketGitRepoStorage> stores = new HashMap<>();
  private final Map<BoardBaseDbo, TicketGitRepoStorage> opened = new ConcurrentHashMap<>();

  private final DisplayChanges changes = new DisplayChanges();

  public DisplayChanges changes() {
    return changes;
  }

  @EventListener(OwnershipAcquired.class)
  synchronized void discardStores() {
    opened.clear();
    stores.clear();
  }

  Map<BoardBaseDbo, TicketGitRepoStorage> opened() {
    return Map.copyOf(opened);
  }

  /** Check freshness without building a repository facade or opening an unseen board. */
  public Optional<UUID> displayRevision(BoardBaseDbo board) {
    return Optional.ofNullable(opened.get(board)).map(TicketGitRepoStorage::displayRevision);
  }

  /** Pin only an existing publication, without waiting for a board to open. */
  public Optional<TicketGitRepoStorage> cachedDisplay(BoardBaseDbo board) {
    return Optional.ofNullable(opened.get(board)).map(TicketGitRepoStorage::display);
  }

  public TicketGitRepoStorage display(BoardBaseDbo board) throws IOException {
    final TicketGitRepoStorage ready = opened.get(board);
    return (ready == null ? forBoard(board) : ready).display();
  }

  public synchronized TicketGitRepoStorage forBoard(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.boardCheckoutDirectory(board);
    final TicketGitRepoStorage existing = stores.get(checkout);
    if (existing != null) {
      opened.put(board, existing);
      return existing;
    }
    new BoardDataImport(boards.sourceCheckoutDirectory(board), checkout).tickets();
    final TicketGitRepoStorage opened = new TicketGitRepoStorage(checkout, ids, Clock.systemUTC(),
        () -> settings.loadTicketDefaults(board), documents, (requested, actual, usage) ->
            new TicketCostEstimator(pricing).estimate(requested, actual, usage));
    opened.onDisplayChange(() -> changes.signal(board.id()));
    opened.resolveCategoriesWith(memories.forBoard(board));
    opened.allowYoloWhen(() -> settings.yolo(board).enabled());
    opened.onTestingChange(new ReportCapture(board, settings, opened)::record,
        () -> events.publishEvent(new ReportReady(board)));
    opened.timeLog().onChange(event -> events.publishEvent(new QueueChange(board.id(), opened,
        event)));
    opened.onWorkflowChange(change -> alerts.ticket(board, opened, change));
    if (!memories.disabled(board)) {
      memories.suggestionsForBoard(board).recover(opened);
    }
    migrateUsage(opened);
    stores.put(checkout, opened);
    this.opened.put(board, opened);
    return opened;
  }

  /** Call after Git has changed the board data checkout. */
  public void refresh(BoardBaseDbo board) throws IOException {
    final TicketGitRepoStorage store = forBoard(board);
    final BoardCheckpoints checkpoints = new BoardCheckpoints(store, memories.forBoard(board),
        memories.suggestionsForBoard(board), true);
    if (!checkpoints.refresh()) {
      throw new IOException("The board is busy. Retry the refresh.");
    }
  }

  static void migrateUsage(TicketGitRepoStorage store) {
    try {
      KnowledgeStatistics.migrate(store);
    } catch (final IOException | RuntimeException failure) {
      log.warn("Knowledge usage migration paused. Check the history and refresh the board.",
          failure);
    }
  }
}

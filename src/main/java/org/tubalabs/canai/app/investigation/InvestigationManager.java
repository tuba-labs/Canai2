package org.tubalabs.canai.app.investigation;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.preparation.Preparation;

@Service
@RequiredArgsConstructor
public class InvestigationManager {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final InvestigationRunner runner;
  private final InvestigationLogs logs;
  private final RestartAdmission admission;
  private final OperationalAlerts alerts;
  private final Map<Path, InvestigationStore> stores = new HashMap<>();
  private final Map<Key, InvestigationRoom> rooms = new ConcurrentHashMap<>();

  private synchronized InvestigationStore store(BoardBaseDbo board) throws IOException {
    final Path path = boards.checkoutDirectory(board);
    if (!stores.containsKey(path)) {
      final InvestigationStore opened = new InvestigationStore(path);
      opened.exchanges().onAnswer(turn -> alerts.answer(board, turn));
      stores.put(path, opened);
    }
    return stores.get(path);
  }

  public InvestigationDbo create(BoardBaseDbo board, String title) throws IOException {
    return store(board).create(title);
  }

  public List<Preparation> preparations(BoardBaseDbo board) throws IOException {
    return store(board).preparations();
  }

  public List<Card> list(BoardBaseDbo board) throws IOException {
    return store(board).list(settings.cacheLifetimes(board).investigations(), Instant.now());
  }

  public boolean exists(BoardBaseDbo board, UUID id) {
    try {
      return store(board).exists(id);
    } catch (final IOException unavailable) {
      return false;
    }
  }

  public Optional<HarnessProgress> progress(BoardBaseDbo board, UUID id) {
    final InvestigationRoom room = rooms.get(new Key(board.id(), id));
    return room == null ? Optional.empty() : room.activeProgress();
  }

  public InvestigationRoom room(BoardBaseDbo board, UUID id) throws IOException {
    final InvestigationStore store = store(board);
    final Key key = new Key(board.id(), id);
    return rooms.computeIfAbsent(key, ignored -> new InvestigationRoom(board, id, store,
        runner, tickets, logs, admission, () -> rooms.remove(key)));
  }

  @PreDestroy
  void shutdown() {
    rooms.values().forEach(InvestigationRoom::shutdown);
  }

  private record Key(String board, UUID investigation) {
  }
}

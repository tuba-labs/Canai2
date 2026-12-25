package org.tubalabs.canai.app.investigation;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.preparation.Preparation;

@Service
@RequiredArgsConstructor
@Slf4j
public class InvestigationManager {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final InvestigationRunner runner;
  private final InvestigationLogs logs;
  private final YoloInvestigation yolo;
  private final RestartAdmission admission;
  private final OperationalAlerts alerts;
  private final Optional<AgentClient> agent;
  private final Map<Path, InvestigationStores> stores = new HashMap<>();
  private final Map<Key, InvestigationRoom> rooms = new ConcurrentHashMap<>();

  @EventListener(AdmissionOpened.class)
  void reconnect() {
    agent.ifPresent(this::reconnect);
  }

  public void reconnect(AgentClient service) {
    final List<String> calls;
    try {
      calls = service.pendingCalls();
    } catch (final RuntimeException unavailable) {
      log.warn("Could not check active conversations", unavailable);
      return;
    }
    for (final String data : calls) {
      try {
        final InvestigationResume saved = AgentJson.decode(data, InvestigationResume.class);
        final BoardBaseDbo board = boards.find(saved.board())
            .filter(value -> BoardMcpAccess.registration(value).equals(saved.registration()))
            .orElseThrow();
        room(board, saved.chat(), saved.local()).resume(saved);
      } catch (final IOException | RuntimeException unavailable) {
        log.warn("Could not attach to a retained conversation ({})",
            unavailable.getClass().getSimpleName());
      }
    }
  }

  private synchronized InvestigationStores stores(BoardBaseDbo board) throws IOException {
    final Path path = boards.sourceCheckoutDirectory(board);
    if (!stores.containsKey(path)) {
      final IntSupplier lifetime = () -> settings.cacheLifetimes().investigations();
      final InvestigationStore opened = new InvestigationStore(path, false, lifetime);
      opened.resolveCategoriesWith(() -> memories.aliases(board));
      opened.exchanges().onAnswer(turn -> alerts.answer(board, turn));
      stores.put(path, new InvestigationStores(opened,
          new InvestigationStore(path.getParent(), true, lifetime)));
    }
    return stores.get(path);
  }

  public InvestigationDbo create(BoardBaseDbo board, String title) throws IOException {
    return stores(board).ordinary().create(title);
  }

  public InvestigationStore ordinary(BoardBaseDbo board) throws IOException {
    return stores(board).ordinary();
  }

  public List<Preparation> preparations(BoardBaseDbo board) throws IOException {
    return stores(board).ordinary().preparations();
  }

  public InterviewResults interviewResults(BoardBaseDbo board, Predicate<Instant> period)
      throws IOException {
    return stores(board).ordinary().interviewResults(period);
  }

  public void clearSummaries(BoardBaseDbo board) throws IOException {
    final InvestigationStores pair = stores(board);
    pair.ordinary().clearSummaries();
    pair.local().clearSummaries();
  }

  public List<Card> list(BoardBaseDbo board) throws IOException {
    final InvestigationStores pair = stores(board);
    final Instant now = Instant.now();
    return Stream.concat(pair.ordinary().list(now).stream(),
        pair.local().list(now).stream())
        .sorted(Comparator.comparing(Card::activity).reversed().thenComparing(c -> c.item().id()))
        .toList();
  }

  public boolean exists(BoardBaseDbo board, UUID id) {
    try {
      return stores(board).ordinary().exists(id);
    } catch (final IOException unavailable) {
      return false;
    }
  }

  public boolean privateChat(BoardBaseDbo board, UUID id) throws IOException {
    return stores(board).local().exists(id);
  }

  public Optional<HarnessProgress> progress(BoardBaseDbo board, UUID id, boolean local) {
    final InvestigationRoom room = rooms.get(new Key(board.id(), id, local));
    return room == null ? Optional.empty() : room.activeProgress();
  }

  public InvestigationRoom room(BoardBaseDbo board, UUID id) throws IOException {
    return room(board, id, false);
  }

  public InvestigationRoom room(BoardBaseDbo board, UUID id, boolean local) throws IOException {
    final InvestigationStores pair = stores(board);
    final Key key = new Key(board.id(), id, local);
    return rooms.computeIfAbsent(key, ignored -> new InvestigationRoom(board, id, pair,
        local ? pair.local() : pair.ordinary(), runner, yolo, tickets, logs, admission, agent,
        () -> rooms.remove(key)));
  }

  @PreDestroy
  void shutdown() {
    rooms.values().forEach(InvestigationRoom::shutdown);
  }

  private record Key(String board, UUID investigation, boolean local) {
  }
}

package org.tubalabs.canai.app.knowledge.audit;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.knowledge.audit.AuditGenerator.Plan;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.knowledge.audit.AuditDecision;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.memories.AuditCatalog;

@Service
@RequiredArgsConstructor
@Slf4j
public final class KnowledgeAudits {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final AuditGenerator generator;
  private final RestartAdmission admission;
  private final Map<String, AuditProgress> states = new ConcurrentHashMap<>();
  private final Map<String, Object> locks = new ConcurrentHashMap<>();

  private Object lock(BoardBaseDbo board) {
    return locks.computeIfAbsent(board.id(), id -> new Object());
  }

  private AuditStore store(BoardBaseDbo board) throws IOException {
    return new AuditStore(BlogLocation.directory(boards.sourceCheckoutDirectory(board), board));
  }

  public AuditProgress progress(BoardBaseDbo board) {
    return states.getOrDefault(board.id(), AuditProgress.IDLE);
  }

  public void start(BoardBaseDbo board) throws IOException {
    synchronized (lock(board)) {
      requireIdle(board);
      final Plan plan = generator.prepare(board);
      final AuditStore store = store(board);
      final Permit permit = admission.interactive(Operation.KNOWLEDGE_AUDIT, board);
      try {
        states.put(board.id(), new AuditProgress(true, 0, plan.entries().size(), ""));
        Thread.startVirtualThread(() -> run(board, store, plan, permit));
      } catch (final RuntimeException e) {
        states.remove(board.id());
        permit.close();
        throw e;
      }
    }
  }

  private void run(BoardBaseDbo board, AuditStore store, Plan plan, Permit permit) {
    try (permit) {
      final AuditRunDbo report = generator.generate(board, store, plan,
          done -> states.put(board.id(),
              new AuditProgress(true, done, plan.entries().size(), "")));
      synchronized (lock(board)) {
        memories.requireEnabled(board);
        store.publish(report);
        states.remove(board.id());
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not finish knowledge audit for {} ({})", board.id(), e.getClass().getName());
      try {
        if (store.latest().filter(run -> run.id().equals(plan.id())).isEmpty()) {
          store.discard(plan.id());
        }
      } catch (final IOException cleanup) {
        log.warn("Could not remove incomplete knowledge audit {}", plan.id(), cleanup);
      }
      states.put(board.id(), new AuditProgress(false, progress(board).completed(),
          plan.entries().size(), "Audit incomplete. Check testing access, the investigation "
              + "engine and the reply for missing entries or invalid citations. Try again."));
    }
  }

  public Optional<AuditReport> latest(BoardBaseDbo board) throws IOException {
    synchronized (lock(board)) {
      final AuditStore store = store(board);
      final Optional<AuditRunDbo> latest = store.latest();
      if (latest.isEmpty()) {
        return Optional.empty();
      }
      final AuditRunDbo run = latest.orElseThrow();
      return Optional.of(AuditReport.load(store, run,
          AuditEntry.entries(memories.revision(board, run.knowledge()).snapshot()),
          AuditEntry.entries(memories.suggestionsForBoard(board).snapshot())));
    }
  }

  public void decide(BoardBaseDbo board, UUID report, UUID entry, AuditDecision choice,
      int factLimit) throws IOException {
    synchronized (lock(board)) {
      requireIdle(board);
      memories.requireEnabled(board);
      final AuditStore store = store(board);
      final AuditRunDbo run = store.latest().filter(saved -> saved.id().equals(report))
          .orElseThrow(() -> new IllegalArgumentException("Reopen the current report."));
      final Map<UUID, AuditEntry> originals = AuditEntry.entries(
          memories.revision(board, run.knowledge()).snapshot());
      if (!originals.containsKey(entry) || choice.target().filter(id -> !originals.containsKey(id))
          .isPresent()) {
        throw new IllegalArgumentException("Choose entries from this report.");
      }
      final AuditReviewDbo row = store.read(run.id(), entry);
      if (row.decision().isPresent()) {
        throw new IllegalArgumentException("This entry has already been reviewed.");
      }
      final AuditCatalog catalog = new AuditCatalog(memories.forBoard(board),
          memories.lessonsForBoard(board), tickets.forBoard(board), factLimit);
      catalog.apply(originals.get(entry), choice);
      store.save(row.decided(choice));
    }
  }

  private void requireIdle(BoardBaseDbo board) {
    if (progress(board).running()) {
      throw new IllegalArgumentException("An audit is already running for this board.");
    }
  }
}

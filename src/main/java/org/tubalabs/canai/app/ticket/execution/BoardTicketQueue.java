package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.RunReceiptDbo;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Tier;
import org.tubalabs.canai.app.ticket.execution.TicketWorkEligibility.Readiness;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

@Component
@RequiredArgsConstructor
@Slf4j
class BoardTicketQueue {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final HarnessRegistry harnesses;
  private final BoardReadiness readiness;
  private final DependencyGate dependencies;
  private Set<UUID> reported = Set.of();

  private Set<String> availableHarnesses() {
    return Set.copyOf(harnesses.installed().stream().map(Harness::id).toList());
  }

  record Recovery(Set<Key> blocked, List<String> occupiedBoards, boolean waiting) {
    static final Recovery CLEAR = new Recovery(Set.of(), List.of(), false);
  }

  Recovery reconcile(AgentClient client, TicketWorkers workers) throws IOException {
    final List<RunReceiptDbo> pending = client.outstanding();
    final Set<UUID> accounted = new HashSet<>();
    final Set<Key> blocked = new HashSet<>();
    final Set<UUID> unresolved = new HashSet<>();
    boolean waiting = false;
    final List<String> occupied = new ArrayList<>();
    for (final BoardBaseDbo board : boards.list()) {
      final TicketGitRepoStorage store;
      try {
        store = tickets.forBoard(board);
      } catch (final IOException | RuntimeException unavailable) {
        // Unmatched receipts below still protect their ticket and worker slot.
        continue;
      }
      for (final TicketLeaseDbo lease : store.leases().managed()) {
        final UUID exchange = lease.agent().orElseThrow().exchange();
        final boolean matching = pending.stream().anyMatch(run -> run.id().equals(exchange)
            && run.ticket().equals(lease.ticketId().value()) && run.board().equals(board.id()));
        if (matching) {
          accounted.add(exchange);
        }
        final Key key = new Key(board.id(), lease.ticketId());
        if (!workers.isActive(key)) {
          final boolean recorded = store.promptResponses().find(lease.ticketId(), exchange)
              .isPresent();
          if (!recorded && (!matching || !client.known(exchange))) {
            blocked.add(key);
            unresolved.add(exchange);
            if (matching) {
              occupied.add(board.id());
            }
            if (!reported.contains(exchange)) {
              log.error("Unresolved agent run {} on {} for {}. Check service receipts.",
                  exchange, board.id(), lease.ticketId());
            }
            continue;
          }
          final TicketMetadata ticket = store.metadata(lease.ticketId());
          final TicketWorkCandidate candidate = new TicketWorkCandidate(board, store, ticket,
              Tier.RECOVERY, Instant.MIN, lease.heartbeat());
          waiting |= !workers.recover(candidate, lease);
        }
      }
      for (final RunReceiptDbo run : pending) {
        if (!board.id().equals(run.board()) || accounted.contains(run.id())) {
          continue;
        }
        if (store.promptResponses().find(new TicketId(run.ticket()), run.id()).isPresent()) {
          client.acknowledge(run.id());
          accounted.add(run.id());
        }
      }
    }
    for (final RunReceiptDbo run : pending) {
      if (!accounted.contains(run.id())) {
        blocked.add(new Key(run.board(), new TicketId(run.ticket())));
        unresolved.add(run.id());
        occupied.add(run.board());
        if (!reported.contains(run.id())) {
          log.error("Unmatched agent receipt {} on {} for {}. Check the ticket lease.",
              run.id(), run.board(), run.ticket());
        }
      }
    }
    reported = Set.copyOf(unresolved);
    return new Recovery(Set.copyOf(blocked), List.copyOf(occupied), waiting);
  }

  TicketCapacity capacity(int shared) throws IOException {
    final Map<BoardBaseDbo, BoardSettingsDbo> scheduling = new LinkedHashMap<>();
    for (final BoardBaseDbo board : boards.list()) {
      try {
        scheduling.put(board, settings.boardScheduling(board));
      } catch (final IOException | RuntimeException e) {
        log.warn("Could not read scheduling settings for board {}", board.id(), e);
      }
    }
    return new TicketCapacity(shared, scheduling);
  }

  List<TicketWorkCandidate> scan(BoardSettingsDbo app, Instant now, Predicate<Key> active)
      throws IOException {
    return scan(boards.list(), app, now, active);
  }

  List<TicketWorkCandidate> scan(Collection<BoardBaseDbo> registered, BoardSettingsDbo app,
      Instant now, Predicate<Key> active) {
    final Set<String> available = availableHarnesses();
    return registered.stream()
        .flatMap(board -> scanBoard(board, app, now, active, available).stream())
        .toList();
  }

  private List<TicketWorkCandidate> scanBoard(BoardBaseDbo board, BoardSettingsDbo app, Instant now,
      Predicate<Key> active, Set<String> available) {
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final Instant cutoff = now.minus(settings.recoveryTimeout(app));
      final List<TicketMetadata> waiting = store.tickets().listActive().stream()
          .filter(TicketWorkEligibility::canInspect)
          .filter(ticket -> !active.test(new Key(board.id(), ticket.id())))
          .toList();
      final boolean skipDreams = waiting.stream().anyMatch(t -> t.ticketSubState()
          .filter(step -> step == STEPS.DREAMING || step == STEPS.CODE_HEALTH).isPresent())
          && settings.knowledgeDisabled(board);
      final boolean checkBranches = waiting.stream().anyMatch(TicketWorkEligibility::needsWorkspace);
      final boolean availableBranches = !checkBranches || readiness.canAttempt(board, now);
      final DependencyGate.Snapshot snapshot = dependencies.snapshot(board, store);
      return waiting.stream()
          .filter(ticket -> !skipDreams || ticket.ticketSubState()
              .filter(step -> step == STEPS.DREAMING || step == STEPS.CODE_HEALTH).isEmpty())
          .flatMap(ticket -> inspect(board, store, ticket, now, cutoff, available).stream())
          .filter(candidate -> candidate.repair() || (availableBranches
              || !TicketWorkEligibility.needsWorkspace(candidate.ticket()))
              && eligible(snapshot, candidate))
          .toList();
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not scan board {} for ticket work", board.id(), e);
      return List.of();
    }
  }

  private boolean eligible(DependencyGate.Snapshot snapshot, TicketWorkCandidate candidate) {
    final TicketMetadata ticket = candidate.ticket();
    final DependencyGate.Decision decision = snapshot.check(ticket);
    if (decision.automatic()) {
      try {
        dependencies.refreshAutomatically(candidate.board(), candidate.store(), ticket.id(),
            ticket.version());
      } catch (final IOException | RuntimeException failure) {
        log.warn("Cannot refresh checkout for {}", ticket.id(), failure);
      }
      // The refresh changed the ticket version. Reclassify it on the next scan.
      return false;
    }
    return decision.allowed();
  }

  private Optional<TicketWorkCandidate> inspect(BoardBaseDbo board, TicketGitRepoStorage store,
      TicketMetadata ticket, Instant now, Instant cutoff, Set<String> available) {
    try {
      return classify(board, store, ticket, now, cutoff, available);
    } catch (final NoSuchElementException e) {
      return Optional.empty();
    } catch (final IOException | TicketStorageException | IllegalArgumentException e) {
      log.warn("Could not inspect work for ticket {} on board {}", ticket.id(), board.id(), e);
      return Optional.empty();
    }
  }

  private Optional<TicketWorkCandidate> classify(BoardBaseDbo board, TicketGitRepoStorage store,
      TicketMetadata ticket, Instant now, Instant cutoff, Set<String> available)
      throws IOException {
    final TicketId id = ticket.id();
    if (ticket.type() == TicketType.YOLO && !settings.yolo(board).enabled()) {
      return Optional.empty();
    }
    final Optional<TicketLeaseDbo> lease = store.leases().current(id);
    if (TicketWorkEligibility.hasActiveLease(lease, now, cutoff)
        || ticket.status() == TicketStatus.RUNNING && store.pausedExchange(id).isPresent()) {
      return Optional.empty();
    }
    if (ticket.status() == TicketStatus.TODO) {
      final TicketSubState first = TicketWorkEligibility.initialStep(ticket);
      if (!TicketWorkEligibility.canContinue(ticket, first, available)) {
        return Optional.empty();
      }
      return Optional.of(new TicketWorkCandidate(board, store, ticket, Tier.TODO, cutoff,
          Instant.MAX));
    }
    // Even if prerequisites changed, close the request under a lease. The repair worker
    // checks dependencies before invoking the agent, applying its proposal and resuming.
    if (store.repairs().pending(id).isPresent()) {
      return Optional.of(new TicketWorkCandidate(board, store, ticket, Tier.NEEDS_INPUT,
          cutoff, Instant.MAX, true));
    }
    final Optional<Readiness> readiness = runningReadiness(store, ticket, available);
    if (readiness.isEmpty()) {
      return Optional.empty();
    }
    final Instant lastHeartbeat = lease.map(TicketLeaseDbo::heartbeat)
        .orElseGet(() -> store.lastActivity(id).toInstant());
    return readiness.orElseThrow().tier(lease.isPresent(), lastHeartbeat, cutoff)
        .map(tier -> new TicketWorkCandidate(board, store, ticket, tier, cutoff, lastHeartbeat));
  }

  private Optional<Readiness> runningReadiness(TicketGitRepoStorage store,
      TicketMetadata ticket, Set<String> available) throws IOException {
    final TicketId id = ticket.id();
    final TicketSubState step = ticket.ticketSubState().orElse(null);
    if (ticket.health().filter(state -> state.paused()).isPresent()) {
      return Optional.empty();
    }
    if (step == STEPS.CANCELING) {
      return Optional.of(TicketWorkEligibility.cancellation(store.cancellations().current(id)));
    }
    if (step == STEPS.PREPARING_RELEASE || step == STEPS.RELEASING
        || step == STEPS.ARCHIVING) {
      return Optional.of(new Readiness(true, true));
    }
    final boolean integration = step == STEPS.MERGING || step == STEPS.REVERTING;
    if (!integration && !TicketWorkEligibility.canContinue(ticket, step, available)) {
      return Optional.empty();
    }
    final Optional<TicketBlocker> blocker = store.blocker(id);
    if (blocker.filter(item -> item.kind() == TicketBlocker.Kind.AI_TESTS).isPresent()) {
      return Optional.empty();
    }
    final boolean ready = ticket.ready() || blocker.isPresent() && (
        store.input().current(id).filter(TicketInputDbo::readyToResume).isPresent()
        || store.currentRetry(id).isPresent());
    return Optional.of(new Readiness(ready, blocker.isEmpty()));
  }
}

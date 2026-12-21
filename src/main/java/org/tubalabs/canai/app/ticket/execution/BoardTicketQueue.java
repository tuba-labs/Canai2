package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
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
import org.tubalabs.canai.board.RestartBehaviour;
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
  private final TicketCleanupPolicy cleanup;
  private final HarnessRegistry harnesses;
  private final BoardReadiness readiness;
  private final DependencyGate dependencies;

  /** Include Ready dependants before applying the normal, live prerequisite checks. */
  void capture(RestartQueue restart, BoardSettingsDbo app) throws IOException {
    final Set<String> available = availableHarnesses();
    for (final BoardBaseDbo board : boards.list()) {
      try {
        if (settings.boardOverrides(board).restartBehaviour() != RestartBehaviour.DRAIN_ALL) {
          continue;
        }
        restart.include(board.id());
        final TicketGitRepoStorage store = tickets.forBoard(board);
        final Instant now = restart.getCutoff();
        final Instant cutoff = now.minus(settings.recoveryTimeout(board, app));
        for (final TicketMetadata ticket : store.tickets().listActive()) {
          if (TicketWorkEligibility.canInspect(ticket)) {
            captureTicket(restart, board, store, ticket, cutoff, available);
          }
        }
      } catch (final IOException | RuntimeException failure) {
        log.warn("Could not capture restart work on board {}", board.id(), failure);
      }
    }
  }

  private void captureTicket(RestartQueue restart, BoardBaseDbo board, TicketGitRepoStorage store,
      TicketMetadata ticket, Instant cutoff, Set<String> available) {
    final Instant now = restart.getCutoff();
    try {
      store.readSnapshot(ticket.id(), () -> {
        if (!store.lastActivity(ticket.id()).toInstant().isAfter(now)
            && store.metadata(ticket.id()).version() == ticket.version()) {
          inspect(board, store, ticket, now, cutoff, available).ifPresent(restart::capture);
        }
        return null;
      });
    } catch (final NoSuchElementException | TicketStorageException failure) {
      log.warn("Could not capture restart work for ticket {}", ticket.id(), failure);
    }
  }

  private Set<String> availableHarnesses() {
    return Set.copyOf(harnesses.installed().stream().map(Harness::id).toList());
  }

  boolean reconcile(AgentClient client, TicketWorkers workers) throws IOException {
    final List<RunReceiptDbo> pending = client.outstanding();
    final Set<UUID> accounted = new HashSet<>();
    boolean ready = true;
    for (final BoardBaseDbo board : boards.list()) {
      final TicketGitRepoStorage store;
      try {
        store = tickets.forBoard(board);
      } catch (final IOException | RuntimeException unavailable) {
        // An unmatched service receipt below still prevents competing admission.
        continue;
      }
      for (final TicketLeaseDbo lease : store.leases().managed()) {
        final UUID exchange = lease.agent().orElseThrow().exchange();
        final boolean matching = pending.stream().anyMatch(run -> run.id().equals(exchange)
            && run.ticket().equals(lease.ticketId()) && run.board().equals(board.id()));
        if (matching) {
          accounted.add(exchange);
        }
        if (!workers.isActive(new Key(board.id(), lease.ticketId()))) {
          final boolean recorded = store.promptResponses().find(lease.ticketId(), exchange)
              .isPresent();
          if (!recorded && (!matching || !client.known(exchange))) {
            log.error("Unresolved agent run {} on {} for {}. Check service receipts.",
                exchange, board.id(), lease.ticketId());
            ready = false;
            continue;
          }
          final TicketMetadata ticket = store.metadata(lease.ticketId());
          final TicketWorkCandidate candidate = new TicketWorkCandidate(board, store, ticket,
              Tier.RECOVERY, Instant.MIN, lease.heartbeat());
          ready &= workers.recover(candidate, lease);
        }
      }
      for (final RunReceiptDbo run : pending) {
        if (!board.id().equals(run.board()) || accounted.contains(run.id())) {
          continue;
        }
        if (store.promptResponses().find(run.ticket(), run.id()).isPresent()) {
          client.acknowledge(run.id());
          accounted.add(run.id());
        }
      }
    }
    if (pending.stream().anyMatch(run -> !accounted.contains(run.id()))) {
      log.error("Unmatched agent receipts. Restore board registration and ticket leases.");
      return false;
    }
    return ready;
  }

  List<TicketWorkCandidate> scan(BoardSettingsDbo app, Instant now, Predicate<Key> active)
      throws IOException {
    return scan(app, now, active, Optional.empty());
  }

  List<TicketWorkCandidate> scan(BoardSettingsDbo app, Instant now, Predicate<Key> active,
      Optional<RestartQueue> restart) throws IOException {
    final Set<String> available = availableHarnesses();
    return boards.list().stream()
        .filter(board -> restart.isEmpty() || restart.get().includes(board.id()))
        .flatMap(board -> scanBoard(board, app, now, active, available, restart).stream())
        .toList();
  }

  private List<TicketWorkCandidate> scanBoard(BoardBaseDbo board, BoardSettingsDbo app, Instant now,
      Predicate<Key> active, Set<String> available, Optional<RestartQueue> restart) {
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final Instant cutoff = now.minus(settings.recoveryTimeout(board, app));
      final List<TicketMetadata> waiting = store.tickets().listActive().stream()
          .filter(TicketWorkEligibility::canInspect)
          .filter(ticket -> restart.isEmpty() || restart.get().includes(board.id(), ticket))
          .filter(ticket -> !active.test(new Key(board.id(), ticket.id())))
          .toList();
      final boolean checkBranches = waiting.stream().anyMatch(TicketWorkEligibility::needsWorkspace);
      final boolean availableBranches = !checkBranches || readiness.canAttempt(board, now);
      final DependencyGate.Snapshot snapshot = dependencies.snapshot(board, store);
      return waiting.stream()
          .flatMap(ticket -> inspect(board, store, ticket, now, cutoff, available).stream())
          .filter(candidate -> candidate.repair() || (availableBranches
              || !TicketWorkEligibility.needsWorkspace(candidate.ticket()))
              && eligible(snapshot, candidate, restart))
          .toList();
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not scan board {} for ticket work", board.id(), e);
      return List.of();
    }
  }

  private boolean eligible(DependencyGate.Snapshot snapshot, TicketWorkCandidate candidate,
      Optional<RestartQueue> restart) {
    final TicketMetadata ticket = candidate.ticket();
    final DependencyGate.Decision decision = snapshot.check(ticket);
    if (decision.automatic()) {
      try {
        dependencies.refreshAutomatically(candidate.board(), candidate.store(), ticket.id(),
            ticket.version());
        restart.ifPresent(queue -> queue.refreshed(candidate));
      } catch (final IOException | RuntimeException failure) {
        log.warn("Cannot refresh checkout for {}", ticket.id(), failure);
      }
      // The restart changed the ticket version. Reclassify it on the next scan.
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
    if (TicketWorkEligibility.hasActiveLease(lease, now, cutoff)) {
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
    final Optional<Readiness> readiness = runningReadiness(board, store, ticket, available);
    if (readiness.isEmpty()) {
      return Optional.empty();
    }
    final Instant lastHeartbeat = lease.map(TicketLeaseDbo::heartbeat)
        .orElseGet(() -> store.lastActivity(id).toInstant());
    return readiness.orElseThrow().tier(lease.isPresent(), lastHeartbeat, cutoff)
        .map(tier -> new TicketWorkCandidate(board, store, ticket, tier, cutoff, lastHeartbeat));
  }

  private Optional<Readiness> runningReadiness(BoardBaseDbo board, TicketGitRepoStorage store,
      TicketMetadata ticket, Set<String> available) throws IOException {
    final TicketId id = ticket.id();
    final TicketSubState step = ticket.ticketSubState().orElse(null);
    if (step == STEPS.CANCELING) {
      if (cleanup.engine(board).isEmpty()) {
        return Optional.empty();
      }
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

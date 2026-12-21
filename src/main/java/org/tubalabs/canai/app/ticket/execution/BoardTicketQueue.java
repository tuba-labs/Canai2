package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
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
  private final TicketCleanupPolicy cleanup;
  private final HarnessRegistry harnesses;
  private final BoardReadiness readiness;
  private final DependencyGate dependencies;

  List<TicketWorkCandidate> scan(BoardSettingsDbo app, Instant now, Predicate<Key> active)
      throws IOException {
    final Set<String> available = Set.copyOf(
        harnesses.installed().stream().map(Harness::id).toList());
    return boards.list().stream()
        .flatMap(board -> scanBoard(board, app, now, active, available).stream())
        .toList();
  }

  private List<TicketWorkCandidate> scanBoard(BoardBaseDbo board, BoardSettingsDbo app, Instant now,
      Predicate<Key> active, Set<String> available) {
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final Instant cutoff = now.minus(settings.recoveryTimeout(board, app));
      final List<TicketMetadata> waiting = store.tickets().listActive().stream()
          .filter(TicketWorkEligibility::canInspect)
          .filter(ticket -> !active.test(new Key(board.id(), ticket.id())))
          .toList();
      final boolean checkBranches = waiting.stream().anyMatch(TicketWorkEligibility::needsWorkspace);
      final boolean availableBranches = !checkBranches || readiness.canAttempt(board, now);
      final DependencyGate.Snapshot snapshot = dependencies.snapshot(board, store);
      return waiting.stream()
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

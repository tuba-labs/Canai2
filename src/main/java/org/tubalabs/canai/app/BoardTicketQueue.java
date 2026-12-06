package org.tubalabs.canai.app;

import java.io.IOException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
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
  private static final Comparator<Candidate> BY_CREATION =
      Comparator.comparing((Candidate item) -> item.ticket().created().toInstant())
          .thenComparing(item -> item.ticket().id().value()).thenComparing(item -> item.board().id());

  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final BoardTicketCancellation cancellations;
  private final HarnessRegistry harnesses;

  List<Candidate> scan(BoardSettingsDbo app, Instant now, Predicate<Key> active) throws IOException {
    final Set<String> available = Set.copyOf(
        harnesses.installed().stream().map(Harness::id).toList());
    return boards.list().stream()
        .flatMap(board -> scanBoard(board, app, now, active, available).stream())
        .toList();
  }

  private List<Candidate> scanBoard(BoardBaseDbo board, BoardSettingsDbo app, Instant now,
      Predicate<Key> active, Set<String> available) {
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final Instant cutoff = now.minus(settings.recoveryTimeout(board, app));
      return store.tickets().listActive().stream()
          .filter(ticket -> !active.test(new Key(board.id(), ticket.id())))
          .flatMap(ticket -> inspect(board, store, ticket, now, cutoff, available).stream()).toList();
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not scan board {} for ticket work", board.id(), e);
      return List.of();
    }
  }

  private Optional<Candidate> inspect(BoardBaseDbo board, TicketGitRepoStorage store,
      TicketMetadata ticket, Instant now, Instant cutoff, Set<String> available) {
    if (ticket.type() != TicketType.IMPLEMENTATION
        || (ticket.status() != TicketStatus.TODO && ticket.status() != TicketStatus.RUNNING)
        || (ticket.status() == TicketStatus.TODO && !ticket.ready())) {
      return Optional.empty();
    }
    try {
      return classify(board, store, ticket, now, cutoff, available);
    } catch (final NoSuchElementException e) {
      return Optional.empty();
    } catch (final IOException | TicketStorageException | IllegalArgumentException e) {
      log.warn("Could not inspect work for ticket {} on board {}", ticket.id(), board.id(), e);
      return Optional.empty();
    }
  }

  private Optional<Candidate> classify(BoardBaseDbo board, TicketGitRepoStorage store,
      TicketMetadata ticket, Instant now, Instant cutoff, Set<String> available) throws IOException {
    final TicketId id = ticket.id();
    final Optional<TicketLeaseDbo> lease = store.leases().current(id);
    if (lease.filter(value -> value.heartbeat().isAfter(cutoff)
        || value.child().filter(child -> !child.canRecover(now)).isPresent()).isPresent()) {
      return Optional.empty();
    }
    final TicketSubState step = ticket.ticketSubState().orElse(null);
    if (ticket.status() == TicketStatus.TODO) {
      return available.contains(ticket.suggestedDesignEngine().harness())
          ? Optional.of(new Candidate(board, store, ticket, Tier.TODO, cutoff, Instant.MAX))
          : Optional.empty();
    }
    final boolean ready;
    final boolean recoverable;
    if (step == STEPS.CANCELING) {
      if (cancellations.engine(board).isEmpty()) {
        return Optional.empty();
      }
      final Optional<TicketCancellationDbo> job = store.cancellations().current(id);
      ready = job.filter(value -> value.state() == State.QUEUED).isPresent();
      recoverable = job.filter(value -> value.state() == State.RUNNING).isPresent();
    } else if (step == STEPS.DESIGNING || step == STEPS.IMPLEMENTING) {
      final String harness = step == STEPS.DESIGNING ? ticket.suggestedDesignEngine().harness()
          : ticket.suggestedImplementationEngine().harness();
      if (!available.contains(harness)) {
        return Optional.empty();
      }
      final Optional<TicketBlocker> blocker = store.blocker(id);
      ready = blocker.isPresent() && (ticket.ready()
          || store.input().current(id).filter(TicketInputDbo::readyToResume).isPresent()
          || store.currentRetry(id).isPresent());
      recoverable = blocker.isEmpty();
    } else {
      return Optional.empty();
    }
    final Instant lastHeartbeat = lease.map(TicketLeaseDbo::heartbeat)
        .orElseGet(() -> store.lastActivity(id).toInstant());
    if ((recoverable || (ready && lease.isPresent())) && !lastHeartbeat.isAfter(cutoff)) {
      return Optional.of(new Candidate(board, store, ticket, Tier.RECOVERY, cutoff, lastHeartbeat));
    }
    return ready ? Optional.of(new Candidate(board, store, ticket, Tier.NEEDS_INPUT, cutoff,
        lastHeartbeat)) : Optional.empty();
  }

  static Optional<Candidate> next(List<Candidate> candidates, String afterBoard) {
    return candidates.stream().min(Comparator.comparingInt(Candidate::rank)
        .thenComparing(Candidate::order)
        .thenComparing(item -> item.rank() >= 3 && item.board().id().compareTo(afterBoard) <= 0)
        .thenComparing(item -> item.rank() >= 3 ? item.board().id() : "")
        .thenComparing(item -> item.ticket().priority(), Comparator.reverseOrder())
        .thenComparing(BY_CREATION));
  }

  enum Tier {
    RECOVERY, NEEDS_INPUT, TODO
  }

  record Candidate(BoardBaseDbo board, TicketGitRepoStorage store, TicketMetadata ticket,
                   Tier tier, Instant cutoff, Instant heartbeat) {
    int rank() {
      if (tier == Tier.RECOVERY) {
        return 0;
      }
      if (ticket.priority() == TicketPriority.EMERGENCY) {
        return tier == Tier.NEEDS_INPUT ? 1 : 2;
      }
      return tier == Tier.NEEDS_INPUT ? 3 : 4;
    }

    Instant order() {
      return tier == Tier.RECOVERY ? heartbeat : Instant.MAX;
    }

    Key key() {
      return new Key(board.id(), ticket.id());
    }
  }

  record Key(String boardId, TicketId ticketId) {
  }
}

package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.execution.DependencyEvidence.Waiting;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision.State;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.ChildProcess;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;

@Component
@RequiredArgsConstructor
public final class DependencyGate {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();
  private final BoardBaseService boards;
  private final BoardReadiness readiness;
  private final GitMerges git;
  private final GitTicketWorkspace workspace;
  private final CanaiRuntimeDirectory runtime;
  private final BoardSettingsManager settings;

  public Snapshot snapshot(BoardBaseDbo board, TicketGitRepoStorage store) {
    return new Snapshot(board, store);
  }

  boolean allows(TicketExecution execution) {
    return snapshot(execution.board(), execution.store())
        .check(execution.ticket().metadata()).allowed();
  }

  public void refresh(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version,
      UUID revision) throws IOException {
    refresh(board, store, id, version, Optional.of(revision));
  }

  void refreshAutomatically(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id,
      long version) throws IOException {
    refresh(board, store, id, version, Optional.empty());
  }

  private void refresh(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version,
      Optional<UUID> revision) throws IOException {
    final boolean automatic = revision.isEmpty();
    synchronized (store.dependencies()) {
      final Instant cutoff = Instant.now()
          .minus(settings.recoveryTimeout(board, settings.loadScheduling()));
      store.readConsistently(id, () -> {
        final TicketMetadata ticket = store.metadata(id);
        final Snapshot snapshot = snapshot(board, store);
        final Decision decision = snapshot.check(ticket);
        if (ticket.version() != version || !decision.stale()
            || (automatic ? !decision.automatic() : !revision.equals(decision.refreshRevision()))) {
          throw new TicketOptimisticLockingException("Check current ticket and prerequisites.");
        }
        final List<TicketMergeDbo> required = snapshot.verified.values().stream()
            .flatMap(changes -> changes.values().stream()).distinct().toList();
        snapshot.checkout(ticket).refresh(ticket, snapshot.source().orElseThrow(), required,
            automatic, cutoff);
        return null;
      });
    }
  }

  public record Blocker(TicketId id, String reason, boolean needsInput) {
  }

  public record Decision(String reason, State state, List<Blocker> blockers,
                         Optional<UUID> refreshRevision) {
    public enum State {
      ALLOWED, WAITING, MANUAL, REFRESH, AUTOMATIC
    }

    Decision(String reason, State state) {
      this(reason, state, List.of(), Optional.empty());
    }

    public boolean allowed() {
      return state == State.ALLOWED;
    }

    public boolean needsInput() {
      return state == State.MANUAL || state == State.REFRESH;
    }

    public boolean automatic() {
      return state == State.AUTOMATIC;
    }

    public boolean stale() {
      return automatic() || state == State.REFRESH;
    }
  }

  /** One fetched testing tip and one proof per ancestor for this scan only. */
  @RequiredArgsConstructor
  public final class Snapshot {
    private final BoardBaseDbo board;
    private final TicketGitRepoStorage store;
    private final Map<TicketId, Map<TicketId, TicketMergeDbo>> verified = new HashMap<>();
    private final Map<TicketId, Waiting> blocked = new HashMap<>();
    private Optional<Source> current;

    Optional<Source> validatedTip() {
      return current == null ? Optional.empty() : current;
    }

    Optional<Source> source() {
      if (current == null) {
        current = readiness.refresh(board);
      }
      return current;
    }

    public Decision check(TicketMetadata ticket) {
      return check(ticket, false);
    }

    public Decision forCard(TicketMetadata ticket) {
      return check(ticket, true);
    }

    private Decision check(TicketMetadata ticket, boolean allBlockers) {
      if (ticket.type() != TicketType.IMPLEMENTATION || ticket.ticketSubState()
          .filter(step -> step == STEPS.CANCELING || step == STEPS.REVERTING).isPresent()) {
        return new Decision("", State.ALLOWED);
      }
      try {
        if (allBlockers && ticket.status() == TicketStatus.RUNNING && busy(ticket.id())) {
          return new Decision("", State.ALLOWED);
        }
        final Optional<String> pending = store.batches().pending(ticket.id());
        if (pending.isPresent()) {
          return new Decision(pending.get(), State.MANUAL);
        }
        final Map<TicketId, TicketMergeDbo> required = new LinkedHashMap<>();
        final List<Blocker> blockers = new ArrayList<>();
        for (final TicketId target : store.dependencies().list(ticket.id())) {
          try {
            required.putAll(verify(target, new HashSet<>(Set.of(ticket.id()))));
          } catch (final Waiting wait) {
            blockers.add(new Blocker(target, wait.reasonFor(target), wait.needsInput()));
            if (!allBlockers) {
              break;
            }
          }
        }
        if (!blockers.isEmpty()) {
          final Blocker first = blockers.stream().filter(Blocker::needsInput).findFirst()
              .orElse(blockers.getFirst());
          return new Decision(first.id() + " · " + first.reason(),
              first.needsInput() ? State.MANUAL : State.WAITING, List.copyOf(blockers),
              Optional.empty());
        }
        if (!required.isEmpty() && ticket.status() == TicketStatus.RUNNING) {
          return checkout(ticket).check(ticket, List.copyOf(required.values()),
              source().orElseThrow());
        }
        return new Decision("", State.ALLOWED);
      } catch (final IOException | GitCheckoutException failure) {
        return new Decision("Checkout verification inconclusive. Check Git history, "
            + "the ticket branch and its base.", State.MANUAL);
      } catch (final TicketStorageException | NoSuchElementException | IllegalArgumentException e) {
        return new Decision("Check dependency records in Problems for " + ticket.id(),
            State.MANUAL);
      }
    }

    private boolean busy(TicketId id) throws IOException {
      final Optional<TicketLeaseDbo> lease = store.leases().current(id);
      if (lease.isEmpty()) {
        return false;
      }
      final Instant cutoff = Instant.now()
          .minus(settings.recoveryTimeout(board, settings.loadScheduling()));
      return lease.get().heartbeat().isAfter(cutoff)
          || lease.get().child().filter(ChildProcess::alive).isPresent();
    }

    public String reason(TicketId target) {
      try {
        verify(target, new HashSet<>());
        return "Verified on testing";
      } catch (final Waiting wait) {
        return wait.getMessage();
      }
    }

    private Map<TicketId, TicketMergeDbo> verify(TicketId target, Set<TicketId> path) {
      if (!path.add(target)) {
        throw new Waiting(target, "remove the dependency cycle.");
      }
      try {
        if (blocked.containsKey(target)) {
          throw blocked.get(target);
        }
        if (!verified.containsKey(target)) {
          verifyChange(target, path);
        }
        return verified.get(target);
      } catch (final NoSuchElementException missing) {
        throw new Waiting(target, "missing. Restore this ticket or change Depends on.");
      } catch (final IOException | GitCheckoutException failure) {
        throw new Waiting(target, "testing verification inconclusive. "
            + "Check Git access, history and the prerequisite diff.");
      } catch (final TicketStorageException | IllegalArgumentException failure) {
        throw new Waiting(target, "check dependency records in Problems.");
      } finally {
        path.remove(target);
      }
    }

    private void verifyChange(TicketId target, Set<TicketId> path) throws IOException {
      final Map<TicketId, TicketMergeDbo> closure = new LinkedHashMap<>();
      try {
        final TicketMergeDbo merge = new DependencyEvidence(store).checkpoint(target);
        final Source tip = source().orElseThrow(() -> new Waiting(target,
            "cannot fetch testing. Check branch settings and access."));
        if (!tip.branches().testingBranch().orElseThrow()
            .equals(merge.inputs().orElseThrow().targetBranch())
            || !git.retains(boards.sourceCheckoutDirectory(board), tip.commit(),
                merge.inputs().orElseThrow().target(), merge.verified().orElseThrow())) {
          throw new Waiting(target, "testing change missing or reverted. Review and restore it.");
        }
        closure.put(target, merge);
        for (final TicketId parent : store.dependencies().list(target)) {
          closure.putAll(verify(parent, path));
        }
        verified.put(target, closure);
      } catch (final Waiting wait) {
        blocked.put(target, wait);
        throw wait;
      }
    }

    private DependencyCheckout checkout(TicketMetadata ticket) throws IOException {
      return new DependencyCheckout(store, git, workspace, boards.sourceCheckoutDirectory(board),
          TicketWorkspace.directory(runtime, board, ticket.id()));
    }
  }
}

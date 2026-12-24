package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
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
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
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
  private final Map<Path, Proofs> latest = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void discardProofs() {
    latest.clear();
  }

  public UUID displayRevision(Path checkout) {
    return latest.getOrDefault(checkout, Proofs.EMPTY).revision();
  }

  public Snapshot display(BoardBaseDbo board, TicketGitRepoStorage view) {
    return new Snapshot(board, view, latest.getOrDefault(view.checkout(), Proofs.EMPTY));
  }

  /** Each background pass publishes together. Workers still obtain independent proofs. */
  public void verifyForDisplay(BoardBaseDbo board, TicketGitRepoStorage store) {
    final TicketGitRepoStorage view = store.display();
    final Snapshot scan = snapshot(board, view);
    for (final TicketMetadata ticket : view.tickets().listActive()) {
      scan.forCard(ticket);
    }
    latest.compute(view.checkout(), (path, previous) -> previous != null
        && previous.evidence().equals(scan.evidence) && previous.pins().equals(scan.checkouts)
        ? previous : new Proofs(Map.copyOf(scan.evidence), Map.copyOf(scan.checkouts),
            UUID.randomUUID()));
  }

  private record Proofs(Map<TicketMergeDbo, Membership> evidence,
                        Map<TicketMetadata, Checkout> pins, UUID revision) {
    static final Proofs EMPTY = new Proofs(Map.of(), Map.of(), UUID.randomUUID());
  }

  private record Checkout(Map<TicketId, TicketMergeDbo> required, List<TicketRefreshDbo> history,
                          Decision result) {
  }

  public Snapshot snapshot(BoardBaseDbo board, TicketGitRepoStorage store) {
    return new Snapshot(board, store, null);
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
          .minus(settings.recoveryTimeout(settings.loadScheduling()));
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

    public UUID adviceReference(long version) {
      return UUID.nameUUIDFromBytes(("dependency/" + version + "/" + this)
          .getBytes(StandardCharsets.UTF_8));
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
    private final Proofs cached;
    private final Map<TicketMergeDbo, Membership> evidence = new HashMap<>();
    private final Map<TicketMetadata, Checkout> checkouts = new HashMap<>();
    private final Map<TicketId, Map<TicketId, TicketMergeDbo>> verified = new HashMap<>();
    private final Map<TicketId, Waiting> blocked = new HashMap<>();
    private Optional<Source> current;
    private Optional<PreparationTimer> timer = Optional.empty();

    public UUID displayRevision() {
      return cached.revision();
    }

    Snapshot measuring(PreparationTimer preparation) {
      timer = Optional.of(preparation);
      return this;
    }

    Optional<Source> validatedTip() {
      return current == null ? Optional.empty() : current;
    }

    Optional<Source> source() {
      if (current == null) {
        try (final Span ignored = timer.map(value -> value.measure(Phase.FETCH))
            .orElse(() -> {})) {
          current = readiness.refresh(board);
        }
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
      if (ticket.type() == TicketType.RELEASE_CANDIDATE || ticket.ticketSubState()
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
        if (!required.isEmpty() && ticket.type().implementation()
            && ticket.status() == TicketStatus.RUNNING) {
          return checkCheckout(ticket, required);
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
          .minus(settings.recoveryTimeout(settings.loadScheduling()));
      return lease.get().agent().isPresent() || lease.get().heartbeat().isAfter(cutoff)
          || lease.get().child().filter(ChildProcess::alive).isPresent();
    }

    private Decision checkCheckout(TicketMetadata ticket, Map<TicketId, TicketMergeDbo> required) {
      // Reserving and failing a refresh leave the ticket version unchanged.
      final List<TicketRefreshDbo> history = store.refreshes().history(ticket.id());
      if (cached != null) {
        final Checkout proof = cached.pins().get(ticket);
        return proof != null && proof.required().equals(required) && proof.history().equals(history)
            ? proof.result()
            : new Decision("Checking the ticket checkout against testing.", State.WAITING);
      }
      final Decision result = verifyCheckout(ticket, List.copyOf(required.values()), history);
      checkouts.put(ticket, new Checkout(Map.copyOf(required), history, result));
      return result;
    }

    private Decision verifyCheckout(TicketMetadata ticket, List<TicketMergeDbo> required,
        List<TicketRefreshDbo> attempts) {
      try {
        return checkout(ticket).check(ticket, required, source().orElseThrow(), attempts);
      } catch (final IOException | GitCheckoutException failure) {
        final CheckoutRecoveryHistory history = new CheckoutRecoveryHistory(attempts, required);
        return new Decision("Checkout verification inconclusive for " + history.prerequisites()
            + ". Check Git history, the ticket branch and its base."
            + CheckoutRecoveryHistory.summary(history.matching()), State.MANUAL);
      } catch (final TicketStorageException | NoSuchElementException | IllegalArgumentException e) {
        return new Decision("Check dependency records in Problems for " + ticket.id(),
            State.MANUAL);
      }
    }

    public String reason(TicketId target) {
      try {
        verify(target, new HashSet<>());
        if (store.dependencies().acceptedParents(target).isPresent()) {
          return "YOLO accepted on the server";
        }
        if (store.metadata(target).type() == TicketType.TEST_FEATURE) {
          return "Feature report accepted";
        }
        return store.metadata(target).type() == TicketType.MAINTENANCE
            ? "Maintenance accepted" : "Verified on testing";
      } catch (final Waiting wait) {
        return wait.getMessage();
      }
    }

    private Map<TicketId, TicketMergeDbo> verify(TicketId target, Set<TicketId> path) {
      if (store.historyLoading(target)) {
        throw new Waiting(target, "loading ticket history.", false);
      }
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
      } catch (final TicketStorageException | IllegalArgumentException failure) {
        throw new Waiting(target, "check dependency records in Problems.");
      } finally {
        path.remove(target);
      }
    }

    private void verifyChange(TicketId target, Set<TicketId> path) {
      final Map<TicketId, TicketMergeDbo> closure = new LinkedHashMap<>();
      try {
        final Optional<List<TicketId>> accepted = store.dependencies().acceptedParents(target);
        if (accepted.isPresent()) {
          for (final TicketId parent : accepted.orElseThrow()) {
            closure.putAll(verify(parent, path));
          }
          verified.put(target, closure);
          return;
        }
        if (store.metadata(target).type() == TicketType.YOLO) {
          throw new Waiting(target, "waiting for YOLO acceptance.", false);
        }
        if (store.metadata(target).type() == TicketType.MAINTENANCE
            || store.metadata(target).type() == TicketType.TEST_FEATURE
            || store.reviewOnly(target, store.metadata(target).responseVersion())) {
          new DependencyEvidence(store).requireAccepted(target);
        } else {
          closure.put(target, verifiedMerge(target));
        }
        for (final TicketId parent : store.dependencies().list(target)) {
          closure.putAll(verify(parent, path));
        }
        verified.put(target, closure);
      } catch (final Waiting wait) {
        blocked.put(target, wait);
        throw wait;
      }
    }

    private TicketMergeDbo verifiedMerge(TicketId target) {
      final TicketMergeDbo merge = new DependencyEvidence(store).checkpoint(target);
      if (cached != null && !cached.evidence().containsKey(merge)) {
        throw new Waiting(target, "checking the change on testing.", false);
      }
      final Membership result = cached == null
          ? verifyTesting(merge) : cached.evidence().get(merge);
      evidence.put(merge, result);
      if (result != Membership.RETAINED) {
        throw new Waiting(target, DependencyEvidence.failure(result, "testing"));
      }
      return merge;
    }

    private Membership verifyTesting(TicketMergeDbo merge) {
      final Optional<Source> tip = source();
      if (tip.isEmpty()) {
        return Membership.UNAVAILABLE;
      }
      try {
        if (!tip.get().branches().testingBranch().orElseThrow()
            .equals(merge.inputs().orElseThrow().targetBranch())) {
          return Membership.INVALID;
        }
        final Path repo = boards.sourceCheckoutDirectory(board);
        return git.testing(repo, tip.get().commit(), merge.inputs().orElseThrow().target(),
            merge.verified().orElseThrow());
      } catch (final IOException | GitCheckoutException failure) {
        return Membership.FAILED;
      }
    }

    private DependencyCheckout checkout(TicketMetadata ticket) throws IOException {
      final Path repo = boards.sourceCheckoutDirectory(board);
      return new DependencyCheckout(store, git, workspace, repo,
          TicketWorkspace.directory(runtime, board, ticket.id()));
    }
  }
}

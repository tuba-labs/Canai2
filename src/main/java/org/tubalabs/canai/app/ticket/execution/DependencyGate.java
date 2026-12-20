package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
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
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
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
  private final Map<Path, Proofs> latest = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void discardProofs() {
    latest.clear();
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
    latest.put(view.checkout(), new Proofs(Map.copyOf(scan.evidence), Map.copyOf(scan.checkouts)));
  }

  private record Proofs(Map<TicketMergeDbo, String> evidence, Map<TicketMetadata, Checkout> pins) {
    static final Proofs EMPTY = new Proofs(Map.of(), Map.of());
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

  public void refresh(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version)
      throws IOException {
    refresh(board, store, id, version, false);
  }

  void refresh(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id, long version,
      boolean automatic) throws IOException {
    synchronized (store.dependencies()) {
      final TicketMetadata ticket = store.metadata(id);
      final Snapshot snapshot = snapshot(board, store);
      final Decision decision = snapshot.check(ticket);
      if (ticket.version() != version || !decision.stale() || automatic && !decision.automatic()) {
        throw new TicketOptimisticLockingException("Check current ticket and prerequisites.");
      }
      final Instant cutoff = Instant.now()
          .minus(settings.recoveryTimeout(board, settings.loadScheduling()));
      final DependencyCheckout checkout = snapshot.checkout(ticket);
      final List<TicketMergeDbo> required = snapshot.verified.values().stream()
          .flatMap(changes -> changes.values().stream()).distinct().toList();
      store.readConsistently(id, () -> {
        checkout.refresh(ticket, snapshot.source().orElseThrow(), required, automatic, cutoff);
        return null;
      });
    }
  }

  public record Blocker(TicketId id, String reason) {
  }

  public record Decision(String reason, boolean stale, boolean automatic,
                         List<Blocker> blockers) {
    Decision(String reason, boolean stale) {
      this(reason, stale, false, List.of());
    }

    public boolean allowed() {
      return reason.isEmpty();
    }
  }

  /** One fetched testing tip and one proof per ancestor for this scan only. */
  @RequiredArgsConstructor
  public final class Snapshot {
    private final BoardBaseDbo board;
    private final TicketGitRepoStorage store;
    private final Proofs cached;
    private final Map<TicketMergeDbo, String> evidence = new HashMap<>();
    private final Map<TicketMetadata, Checkout> checkouts = new HashMap<>();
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
        return new Decision("", false);
      }
      try {
        final Optional<String> pending = store.batches().pending(ticket.id());
        if (pending.isPresent()) {
          return new Decision(pending.get(), false);
        }
        final Map<TicketId, TicketMergeDbo> required = new LinkedHashMap<>();
        final List<Blocker> blockers = new ArrayList<>();
        for (final TicketId target : store.dependencies().list(ticket.id())) {
          try {
            required.putAll(verify(target, new HashSet<>(Set.of(ticket.id()))));
          } catch (final Waiting wait) {
            blockers.add(new Blocker(target, wait.reasonFor(target)));
            if (!allBlockers) {
              break;
            }
          }
        }
        if (!blockers.isEmpty()) {
          final Blocker first = blockers.getFirst();
          return new Decision(first.id() + " · " + first.reason(), false, false,
              List.copyOf(blockers));
        }
        if (!required.isEmpty() && ticket.status() == TicketStatus.RUNNING) {
          return checkCheckout(ticket, required);
        }
        return new Decision("", false);
      } catch (final IOException | GitCheckoutException failure) {
        return new Decision("Checkout verification inconclusive. Check Git history, "
            + "the ticket branch and its base.", false);
      } catch (final TicketStorageException | NoSuchElementException | IllegalArgumentException e) {
        return new Decision("Check dependency records in Problems for " + ticket.id(), false);
      }
    }

    private Decision checkCheckout(TicketMetadata ticket, Map<TicketId, TicketMergeDbo> required)
        throws IOException {
      // Reserving and failing a refresh leave the ticket version unchanged.
      final List<TicketRefreshDbo> history = store.refreshes().history(ticket.id());
      if (cached != null) {
        final Checkout proof = cached.pins().get(ticket);
        return proof != null && proof.required().equals(required) && proof.history().equals(history)
            ? proof.result() : new Decision("Checking the ticket checkout against testing.", false);
      }
      final Decision result = checkout(ticket).check(ticket, List.copyOf(required.values()),
          history);
      checkouts.put(ticket, new Checkout(Map.copyOf(required), history, result));
      return result;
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
      if (store.historyLoading(target)) {
        throw new Waiting(target, "loading ticket history.");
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
        final String issue = cached == null ? verifyTesting(merge)
            : cached.evidence().getOrDefault(merge, "checking the change on testing.");
        evidence.put(merge, issue);
        if (!issue.isEmpty()) {
          throw new Waiting(target, issue);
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

    private String verifyTesting(TicketMergeDbo merge) throws IOException {
      final Optional<Source> tip = source();
      if (tip.isEmpty()) {
        return "cannot fetch testing. Check branch settings and access.";
      }
      if (!tip.get().branches().testingBranch().orElseThrow()
          .equals(merge.inputs().orElseThrow().targetBranch())
          || !git.retains(boards.sourceCheckoutDirectory(board), tip.get().commit(),
              merge.inputs().orElseThrow().target(), merge.verified().orElseThrow())) {
        return "testing change missing or reverted. Review and restore it.";
      }
      return "";
    }

    private DependencyCheckout checkout(TicketMetadata ticket) throws IOException {
      return new DependencyCheckout(store, git, workspace, boards.sourceCheckoutDirectory(board),
          TicketWorkspace.directory(runtime, board, ticket.id()));
    }
  }
}

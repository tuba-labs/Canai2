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
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;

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

  private record Checkout(Map<TicketId, TicketMergeDbo> required, Decision result) {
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
    synchronized (store.dependencies()) {
      final TicketMetadata ticket = store.metadata(id);
      final Snapshot snapshot = snapshot(board, store);
      if (ticket.version() != version || ticket.status() != TicketStatus.RUNNING
          || !snapshot.check(ticket).stale()
          || store.input().current(id).filter(round -> !round.readyToResume()).isPresent()
          || !store.leases().idle(id, Instant.now()
              .minus(settings.recoveryTimeout(board, settings.loadScheduling())))) {
        throw new TicketOptimisticLockingException(
            "Finish any interview and wait for an idle, stale attempt before refreshing.");
      }
      final Source source = snapshot.source().orElseThrow();
      final String branch = TicketBranchName.forTicket(ticket);
      if (source.branches().testingBranch().filter(branch::equals).isPresent()
          || source.branches().deploymentBranch().filter(branch::equals).isPresent()) {
        throw new TicketOptimisticLockingException("Choose distinct board and ticket branches.");
      }
      workspace.refresh(boards.checkoutDirectory(board),
          TicketWorkspace.directory(runtime, board, id), branch, source.commit(),
          ticket.ticketSubState().filter(STEPS.DESIGNING::equals).isPresent(),
          () -> store.restartAttempt(id, version));
    }
  }

  public record Blocker(TicketId id, String reason) {
  }

  public record Decision(String reason, boolean stale, List<Blocker> blockers) {
    private Decision(String reason, boolean stale) {
      this(reason, stale, List.of());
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
          return new Decision(first.id() + " · " + first.reason(), false, List.copyOf(blockers));
        }
        if (!required.isEmpty() && ticket.status() == TicketStatus.RUNNING) {
          if (cached != null) {
            final Checkout checkout = cached.pins().get(ticket);
            return checkout != null && checkout.required().equals(required) ? checkout.result()
                : new Decision("Checking the ticket checkout against testing.", false);
          }
          final Decision result = pins(ticket, required);
          checkouts.put(ticket, new Checkout(Map.copyOf(required), result));
          return result;
        }
        return new Decision("", false);
      } catch (final IOException | GitCheckoutException failure) {
        return new Decision("Cannot verify testing. Check Git access and branch settings.", false);
      } catch (final TicketStorageException | NoSuchElementException | IllegalArgumentException e) {
        return new Decision("Check dependency records in Problems for " + ticket.id(), false);
      }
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
        throw new Waiting(target, "cannot verify testing. Check Git access and branch settings.");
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
          || !retains(new Pin(boards.checkoutDirectory(board), tip.get().commit()), merge)) {
        return "testing change missing or reverted. Review and restore it.";
      }
      return "";
    }

    private Decision pins(TicketMetadata ticket, Map<TicketId, TicketMergeDbo> required)
        throws IOException {
      final Path repo = boards.checkoutDirectory(board);
      final Optional<TicketMergeDbo> merge = store.merges()
          .find(ticket.id(), TicketMergeDbo.key(ticket.id()));
      final Optional<String> rework = merge.filter(item -> item.reworkExchange().isPresent())
          .map(TicketMergeDbo::source);
      final List<Pin> pins = workspace.pins(repo,
          TicketWorkspace.directory(runtime, board, ticket.id()), TicketBranchName.forTicket(ticket),
          rework);
      for (final TicketMergeDbo change : required.values()) {
        if (pins.stream().distinct().anyMatch(pin -> !retains(pin, change))
            || ticket.ticketSubState().filter(STEPS.MERGING::equals).isPresent()
            && merge.filter(item -> !retains(new Pin(repo, item.source()), change)
            || item.inputs().filter(refs -> !retains(new Pin(repo, refs.target()), change))
                .isPresent()).isPresent()) {
          return new Decision("Checkout predates " + change.ticketId()
              + " or its change is missing. Refresh from testing.", true);
        }
      }
      return new Decision("", false);
    }

    private boolean retains(Pin pin, TicketMergeDbo change) {
      return git.retains(pin.repository(), pin.revision(),
          change.inputs().orElseThrow().target(), change.verified().orElseThrow());
    }
  }
}

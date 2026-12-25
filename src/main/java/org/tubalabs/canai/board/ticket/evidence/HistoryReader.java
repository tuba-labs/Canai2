package org.tubalabs.canai.board.ticket.evidence;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Cancellation;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Checkpoint;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Delivery;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.MaintenanceEvent;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Member;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Refresh;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Release;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Tested;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Transition;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo.FailedRun;
import org.tubalabs.canai.board.ticket.persistence.FileReleases;
import org.tubalabs.canai.board.ticket.persistence.FileReleases.Memberships;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;

@RequiredArgsConstructor
final class HistoryReader {
  private final TicketGitRepoStorage store;

  TicketHistory read(TicketId id) {
    final Snapshot origin = snapshot(id);
    if (origin.testing().isEmpty() || origin.lifecycle().ticket().maintenance().isPresent()) {
      return origin.view(List.of(), false);
    }

    // No nested ticket locks. Release publication can acquire these locks in a different order.
    final FileReleases candidates = store.releases();
    final Memberships memberships = candidates.memberships(id);
    final List<Release> releases = new ArrayList<>();
    boolean incomplete = memberships.incomplete();
    for (final ReleaseMemberDbo member : memberships.entries()) {
      final TicketId candidate = member.ticketId();
      try {
        releases.add(store.readSnapshot(candidate, () -> release(origin,
            candidates.historicalMember(candidate, id).filter(member::equals).orElseThrow())));
      } catch (final TicketStorageException | NoSuchElementException e) {
        incomplete = true;
      }
    }
    if (!origin.equals(snapshot(id)) || !memberships.equals(candidates.memberships(id))) {
      throw new TicketOptimisticLockingException("Ticket history changed.");
    }
    return origin.view(List.copyOf(releases), incomplete);
  }

  private Release release(Snapshot origin, ReleaseMemberDbo member) {
    final TicketLifecycle release = TicketLifecycle.read(store, store.metadata(member.ticketId()));
    final boolean matches = member.iteration() <= origin.testing().size()
        && origin.testing().get(member.iteration() - 1).checkpoint().flatMap(Checkpoint::verified)
            .filter(member.commit()::equals).isPresent();
    return new Release(member.ticketId(),
        EvidenceText.safe(release.ticket().releaseCandidate().orElseThrow().tagName()),
        member.iteration(), member.commit(), release.closure(), release.accepted(), matches);
  }

  private Snapshot snapshot(TicketId id) {
    return store.readSnapshot(id, () -> {
      final TicketLifecycle lifecycle = TicketLifecycle.read(store,
          TicketQueries.visible(store.metadata(id)));
      final List<Tested> testing = TicketTests.iterations(lifecycle.ticket()).mapToObj(
          iteration -> new Tested(iteration, store.tested(id, iteration).map(Checkpoint::from)))
          .toList();
      final List<Member> members = lifecycle.ticket().type() == TicketType.RELEASE_CANDIDATE
          ? store.releases().historicalMembers(id).stream()
              .map(member -> new Member(member.included(), member.iteration(), member.commit()))
              .sorted(Comparator.comparing(member -> member.ticketId().value())).toList()
          : List.of();
      final List<Refresh> refreshes = store.refreshes().history(id).stream()
          .map(item -> new Refresh(item.ticketVersion(), item.automatic(), item.testing(),
              EvidenceText.safe(item.requirements()), item.started(), item.finished(),
              item.outcome())).toList();
      final List<MaintenanceEvent> maintenance = lifecycle.ticket().maintenance().isEmpty()
          ? List.of() : store.maintenanceEvents().list(id).stream()
              .map(item -> new MaintenanceEvent(item.planId(), item.version(), item.iteration(),
                  item.time(), item.phase(), EvidenceText.safe(item.detail())))
              .sorted(Comparator.comparingLong(MaintenanceEvent::version)).toList();
      return new Snapshot(lifecycle, testing, members, refreshes, maintenance);
    });
  }

  private record Snapshot(TicketLifecycle lifecycle, List<Tested> testing, List<Member> members,
                          List<Refresh> refreshes, List<MaintenanceEvent> maintenance) {
    TicketHistory view(List<Release> releases, boolean incomplete) {
      final Closure closure = lifecycle.closure();
      final List<Release> current = releases.stream().filter(Release::accepted)
          .filter(release -> release.iteration() == lifecycle.ticket().responseVersion()).toList();
      final boolean delivered = !incomplete && closure == Closure.COMPLETED
          && current.size() == 1 && current.getFirst().matchesTestedCommit();
      return new TicketHistory(lifecycle.ticket().id(), lifecycle.ticket().status(), closure,
          delivered ? Delivery.RELEASED : Delivery.UNKNOWN,
          lifecycle.transitions().stream().map(step -> new Transition(step.ticketVersion(),
              step.entered(), step.status(), step.step(), step.failedRun().map(FailedRun::step)))
              .toList(),
          lifecycle.cancellations().stream().map(job -> new Cancellation(job.ticketVersion(),
              job.state(), job.stoppedStep(), job.requestedAt())).toList(),
          lifecycle.merge().map(Checkpoint::from), testing, members, releases, incomplete,
          refreshes, maintenance);
    }
  }
}

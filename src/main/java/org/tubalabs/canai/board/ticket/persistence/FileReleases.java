package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.recovery.RecoveryFailure;
import org.tubalabs.canai.board.ticket.release.CandidateBoard;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo.Kind;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.MergeRefs;

/** One active release per board. Ordinary ticket work is independent of its lifetime. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class FileReleases {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();
  private final TicketBoard board;
  private final FileTickets tickets;
  private final TicketGitRepoStorage store;
  private final ChildRecords<ReleaseMemberDbo> records;

  // Called under the member lock. Never acquire the release lock in reverse order.
  void requireWritable(TicketId id) {
    if (board.indexed(() -> {
      if (!board.files().regular(pointer())) {
        return false;
      }
      final TicketId release = read().ticketId();
      final Path active = board.files().activeTickets().resolve(release.value());
      return !id.equals(release) && board.files().directory(active)
          && board.files().directory(active.resolve(records.document().folder())
          .resolve(ReleaseMemberDbo.key(release, id).toString()));
    })) {
      throw new TicketOptimisticLockingException("Open the release candidate to test this ticket.");
    }
  }

  public TicketDbo archiveMember(ReleaseMemberDbo member, TicketDbo ticket) {
    final TicketMetadata release = store.metadata(member.ticketId());
    if (!release.ticketSubState().equals(Optional.of(STEPS.ARCHIVING))
        || !member.included().equals(ticket.id())
        || !historicalMember(release.id(), ticket.id()).equals(Optional.of(member))) {
      throw new TicketOptimisticLockingException("Release archive changed.");
    }
    return tickets.archiveMember(ticket);
  }

  private Path pointer() {
    return board.files().root().resolve("active-release.yml");
  }

  private ActiveReleaseDbo read() throws IOException {
    if (board.view != null) {
      return board.view.pointers().release().orElseThrow();
    }
    return TicketYaml.read(board.files(), pointer(), ActiveReleaseDbo.class);
  }

  /** Clears a failed release start while the release and its To do ticket are locked. */
  void clearDraftPointer(TicketId id) throws IOException {
    if (board.files().regular(pointer()) && id.equals(read().ticketId())) {
      Files.deleteIfExists(pointer());
      board.pointersChanged();
    }
  }

  public synchronized Optional<TicketMetadata> active() {
    if (board.view != null) {
      return board.view.pointers().release().map(pointer ->
          board.view.active().get(pointer.ticketId())).map(CachedTicket::header)
          .filter(ticket -> ticket.type() == TicketType.RELEASE_CANDIDATE
              && ticket.status() == TicketStatus.RUNNING);
    }
    return board.indexed(() -> {
      if (!board.files().regular(pointer())) {
        return Optional.empty();
      }
      final TicketMetadata release = board.at(read().ticketId(), board::metadata);
      if (release.type() != TicketType.RELEASE_CANDIDATE) {
        throw new IOException("Invalid active release ticket.");
      }
      if (release.status() != TicketStatus.RUNNING) {
        Files.deleteIfExists(pointer());
        board.pointersChanged();
        return Optional.empty();
      }
      return Optional.of(release);
    });
  }

  /** Historical reads never consult or clean up the active release pointer. */
  public Optional<ReleaseMemberDbo> historicalMember(TicketId release, TicketId included) {
    return records.find(release, ReleaseMemberDbo.key(release, included))
        .filter(member -> member.included().equals(included));
  }

  public record HistoryEntry(TicketId id, String label) {
  }

  public record Memberships(List<ReleaseMemberDbo> entries, boolean incomplete) {
  }

  public Memberships memberships(TicketId included) {
    // Direct repository callers can precede the initial background archive publication.
    if (board.view == null && !store.historyLoaded()) {
      store.reconcileArchive();
    }
    final PublishedTickets view = board.view != null ? board.view : board.cache.view();
    return new Memberships(view.memberships().getOrDefault(included, List.of()),
        view.incompleteHistory());
  }

  public List<HistoryEntry> history(TicketId id) {
    return memberships(id).entries().stream()
        .flatMap(member -> store.readSnapshot(member.ticketId(), () -> entry(member)).stream())
        .toList();
  }

  private Optional<HistoryEntry> entry(ReleaseMemberDbo member) {
    final TicketId id = member.ticketId();
    final TicketMetadata ticket = store.metadata(id);
    if (ticket.type() != TicketType.RELEASE_CANDIDATE || ticket.status() != TicketStatus.DONE
        || board.view == null && historicalMember(id, member.included())
            .filter(member::equals).isEmpty()) {
      return Optional.empty();
    }
    return store.candidateTests().decision(id).map(event -> new HistoryEntry(id,
        event.kind() == Kind.APPROVE
            ? "Released " + ticket.releaseCandidate().orElseThrow().tagName()
            : "Rejected candidate"));
  }

  public List<ReleaseMemberDbo> historicalMembers(TicketId release) {
    return records.list(release);
  }

  public List<ReleaseMemberDbo> members(TicketId id) {
    final ActiveReleaseDbo saved = board.indexed(this::read);
    final List<ReleaseMemberDbo> included = records.list(id);
    if (!saved.ticketId().equals(id) || saved.memberCount() != included.size()) {
      throw new TicketOptimisticLockingException("The release membership is incomplete.");
    }
    return included;
  }

  public Optional<TicketLeaseDbo> claim(TicketMetadata ticket, UUID instance, Instant cutoff) {
    if (ticket.type() == TicketType.RELEASE_CANDIDATE
        && active().filter(item -> item.id().equals(ticket.id())).isEmpty()) {
      return Optional.empty();
    }
    return store.leases().claim(ticket, instance, cutoff);
  }

  public synchronized void start(TicketId id, long version, MergeRefs refs,
      Predicate<String> contains) {
    final TicketDbo ticket = require(id, version);
    if (active().isPresent() || ticket.status() != TicketStatus.TODO) {
      throw new TicketOptimisticLockingException("A release has already started.");
    }
    final ReleaseCandidate draft = ticket.releaseCandidate().orElseThrow();
    if (!draft.sourceBranch().equals(refs.sourceBranch())
        || !draft.targetBranch().equals(refs.targetBranch())
        && !refs.targetBranch().equals("canai-rc/" + id.value())
        || refs.tag().filter(draft.tagName()::equals).isEmpty()) {
      throw new TicketOptimisticLockingException("Check the release branches and tag.");
    }
    final List<ReleaseMemberDbo> members =
        new ReleaseMembership(board, store).capture(id, contains);
    final TicketDbo next = ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(STEPS.PREPARING_RELEASE)).ready(true)
        .releaseCandidate(Optional.of(draft.toBuilder().commitId(refs.source())
            .targetBranch(refs.targetBranch()).build())).build();
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id),
        refs.source(), Optional.of(refs), Optional.empty());
    new ReleaseReview(store).whenReady(members, () -> {
      board.indexed(() -> {
        board.files().writeText(pointer(), new String(TicketYaml.bytes(
            new ActiveReleaseDbo(id, members.size())), StandardCharsets.UTF_8));
        board.pointersChanged();
        return null;
      });
      tickets.saveWithChildren(next, (saved, write) -> {
        store.merges().stage(write, checkpoint, Optional.empty());
        for (final ReleaseMemberDbo member : members) {
          records.stage(write, member, Optional.empty());
          store.candidateTests().capture(write, member);
        }
      });
    });
  }

  public void decide(TicketId id, long version, boolean accept, String commit) {
    decide(id, version, accept, commit, "");
  }

  public synchronized void decide(TicketId id, long version, boolean accept, String commit,
      String confirmation) {
    decide(id, version, accept, commit, confirmation, 0, "");
  }

  public synchronized void decide(TicketId id, long version, boolean accept, String commit,
      String confirmation, int sequence, String comment) {
    final TicketDbo ticket = require(id, version);
    if (active().filter(item -> item.id().equals(id)).isEmpty()) {
      throw new TicketOptimisticLockingException("The release is unavailable.");
    }
    final TicketSubState step = ticket.ticketSubState().orElseThrow();
    if (!accept && step == STEPS.PREPARATION_FAILED) {
      tickets.saveTicket(ticket.toBuilder().status(TicketStatus.DONE)
          .ticketSubState(Optional.empty()).ready(false).text("Preparation canceled.").build());
      return;
    }
    if (step != STEPS.AWAITING_ACCEPTANCE
        || !ticket.releaseCandidate().orElseThrow().commitId().equals(commit)) {
      throw new TicketOptimisticLockingException("The release changed before acceptance.");
    }
    final CandidateTests tests = store.candidateTests();
    final CandidateBoard current = tests.view(id);
    final Optional<CandidateEventDbo> previous = current.decision();
    if (previous.isEmpty()) {
      tests.require(id, version, sequence);
    } else if ((previous.get().kind() == Kind.APPROVE) != accept) {
      throw new TicketOptimisticLockingException("Retry the recorded release decision.");
    }
    new ReleaseReview(store).whenReady(members(id), () -> store.readConsistently(id, () -> {
      final TicketDbo next = ticket.toBuilder().ticketSubState(Optional.of(STEPS.RELEASING))
          .ready(true).text("").build();
      final Supplier<TicketDbo> save = () -> tickets.saveWithChildren(next, (saved, write) -> {
        if (previous.isEmpty()) {
          tests.decide(write, current, accept, comment);
        }
      });
      return RecoveryFailure.current(store, ticket.metadata())
          .map(failure -> store.recoveries().retry(id, failure.attempt(), confirmation, save))
          .orElseGet(save);
    }));
  }

  public synchronized void retryPreparation(TicketId id, long version, String confirmation) {
    if (active().filter(item -> item.id().equals(id)).isEmpty()) {
      throw new TicketOptimisticLockingException("The release is unavailable.");
    }
    new ReleaseReview(store).whenReady(members(id), () -> store.readConsistently(id, () -> {
      final TicketDbo ticket = require(id, version);
      final RecoveryFailure failure = RecoveryFailure.current(store, ticket.metadata())
          .filter(item -> item.kind() == RecoveryFailure.Kind.PREPARATION)
          .orElseThrow(() -> new TicketOptimisticLockingException("Release preparation changed."));
      return store.recoveries().retry(id, failure.attempt(), confirmation,
          () -> tickets.saveTicket(ticket.toBuilder().ticketSubState(
              Optional.of(STEPS.PREPARING_RELEASE)).ready(true).text("").build()));
    }));
  }

  private TicketDbo require(TicketId id, long version) {
    return tickets.find(id).filter(ticket -> ticket.version() == version
        && ticket.type() == TicketType.RELEASE_CANDIDATE)
        .orElseThrow(() -> new TicketOptimisticLockingException("The release has changed."));
  }
}

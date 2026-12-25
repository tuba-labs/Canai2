package org.tubalabs.canai.board.ticket.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Delivery;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory.Release;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.persistence.FileReleases.HistoryEntry;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.files.EventFixture;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.MergeRefs;

class TicketHistoryTest extends TicketRepositoryFixture {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();
  private static final String SOURCE = "a".repeat(40);
  private static final String TARGET = "b".repeat(40);
  private static final String TESTED = "c".repeat(40);
  private static final String FIX = "d".repeat(40);

  private FileSystem files;

  @RegisterExtension
  final BeforeEachCallback historyStore = test -> {
    if (!test.getTags().contains("native-filesystem")) {
      files = Jimfs.newFileSystem(Configuration.unix());
      checkout = Files.createDirectory(files.getPath("/board"));
    }
  };

  @AfterEach
  void closeFiles() throws IOException {
    if (files != null) {
      files.close();
    }
  }

  @Test
  void recordsAttemptsSeparatelyFromCommittedRestarts() {
    final TicketDbo ticket = step(create(), STEPS.IMPLEMENTING);
    final TicketId id = ticket.id();
    final String requirement = "CA-261219-GHE6VE=" + TESTED;
    final TicketRefreshDbo automatic = store.refreshes().reserve(ticket.metadata(), true,
        requirement, TARGET);
    assertThat(history(id).refreshes()).singleElement().satisfies(item -> {
      assertThat(item.automatic()).isTrue();
      assertThat(item.outcome()).isEqualTo(Outcome.STARTED);
      assertThat(item.finished()).isEmpty();
    });
    store.refreshes().fail(automatic, Outcome.CONFLICT);
    assertThat(history(id).transitions().getLast().version()).isEqualTo(ticket.version());
    final TicketRefreshDbo manual = store.refreshes().reserve(ticket.metadata(), false,
        requirement, TARGET);
    store.restartAttempt(manual);
    assertThat(history(id).transitions().getLast().version()).isEqualTo(ticket.version() + 1);
    assertThat(history(id).refreshes()).hasSize(2).allSatisfy(item -> {
      assertThat(item.outcome())
          .isEqualTo(item.automatic() ? Outcome.CONFLICT : Outcome.RESTARTED);
      assertThat(item.requirements()).isEqualTo(requirement);
      assertThat(item.finished()).isPresent();
    });
  }

  @Test
  @Tag("native-filesystem")
  void distinguishesVerificationTestingArchivalAndTagging() throws IOException {
    final TicketDbo merging = merge(create(), TESTED);
    final TicketId id = merging.id();
    final TicketHistory pending = history(id);
    assertThat(pending.testing()).isEmpty();
    assertThat(pending.checkpoint().orElseThrow().verified()).contains(TESTED);
    assertThat(pending.delivery()).isEqualTo(Delivery.UNKNOWN);
    final TicketDbo testing = store.beginManualTest(merging);
    record(testing, TestResult.PASSED);
    final TicketDbo ready = store.tickets().saveTicket(testing.toBuilder().ready(true).build());
    final TicketDbo first = release("abandoned");
    store.releases().decide(first.id(), first.version(), false, TESTED);
    assertThat(history(first.id()).closure()).isEqualTo(Closure.ACTIVE);
    close(store.tickets().find(first.id()).orElseThrow());
    assertThat(history(first.id()).closure()).isEqualTo(Closure.RELEASE_ABANDONED);
    assertThat(history(id).releases()).singleElement().satisfies(release -> {
      assertThat(release.accepted()).isFalse();
      assertThat(release.matchesTestedCommit()).isTrue();
    });

    final TicketDbo candidate = release("shipped");
    store.releases().decide(candidate.id(), candidate.version(), true, TESTED);
    final TicketDbo releasing = store.tickets().find(candidate.id()).orElseThrow();
    assertThat(history(id).releases()).noneMatch(TicketHistory.Release::accepted);
    final TicketDbo archiving = step(releasing, STEPS.ARCHIVING);
    assertThat(history(id).delivery()).isEqualTo(Delivery.UNKNOWN);
    store.releases().archiveMember(store.releases().members(candidate.id()).getFirst(), ready);
    close(archiving);
    final Path pointer = checkout.resolve(".canai/active-release.yml");
    final String saved = Files.readString(pointer);
    final TicketHistory released = history(id);
    assertThat(released.closure()).isEqualTo(Closure.COMPLETED);
    assertThat(released.delivery()).isEqualTo(Delivery.RELEASED);
    assertThat(released.releases()).filteredOn(TicketHistory.Release::accepted)
        .extracting(TicketHistory.Release::tag).containsExactly("shipped");
    assertThat(history(candidate.id()).members()).containsExactly(
        new TicketHistory.Member(id, 1, TESTED));
    assertThat(Files.readString(pointer)).isEqualTo(saved);
    open();
    final TicketHistory reopened = history(id);
    assertThat(reopened.delivery()).isEqualTo(Delivery.RELEASED);
    assertThat(reopened.releases()).containsExactlyInAnyOrderElementsOf(released.releases());
    assertThat(Files.readString(pointer)).isEqualTo(saved);
    store.merges().edit(id, TicketMergeDbo.testedKey(id, 1),
        checkpoint -> checkpoint.toBuilder().verified(Optional.of(FIX)).build());
    assertThat(history(id).delivery()).isEqualTo(Delivery.UNKNOWN);
  }

  @Test
  void indexesEveryAttemptAcrossReworkWhileKeepingEarlierViewsPinned() {
    final TicketDbo first = store.beginManualTest(merge(create(), TESTED));
    final TicketId id = first.id();
    final TicketDbo failed = step(release("abandoned"), STEPS.PREPARATION_FAILED);
    store.releases().decide(failed.id(), failed.version(), false, TESTED);
    final TicketDbo rejected = release("rejected");
    store.releases().decide(rejected.id(), rejected.version(), false, TESTED);
    close(store.tickets().find(rejected.id()).orElseThrow());
    final TicketDbo second = store.beginManualTest(merge(first, FIX));
    final TicketDbo active = release("fixed", FIX);
    final TicketGitRepoStorage pinned = store.display();
    final TicketHistory pending = new TicketQueries(pinned).history(id);
    assertThat(pending.releases()).extracting(Release::releaseId)
        .isSortedAccordingTo(Comparator.comparing(TicketId::value));
    assertThat(pending.releases()).containsExactlyInAnyOrder(
        new Release(failed.id(), "abandoned", 1, TESTED, Closure.RELEASE_ABANDONED, false, true),
        new Release(rejected.id(), "rejected", 1, TESTED, Closure.RELEASE_ABANDONED, false, true),
        new Release(active.id(), "fixed", 2, FIX, Closure.ACTIVE, false, true));
    approve(active, second);
    final TicketHistory shipped = history(id);
    assertThat(shipped.delivery()).isEqualTo(Delivery.RELEASED);
    assertThat(shipped.releases()).hasSize(3).contains(
        new Release(active.id(), "fixed", 2, FIX, Closure.RELEASE_ACCEPTED, true, true));
    assertThat(new TicketQueries(pinned).history(id)).isEqualTo(pending);
    final HistoryEntry rejection = new HistoryEntry(rejected.id(), "Rejected candidate");
    assertThat(pinned.releases().history(id)).containsExactly(rejection);
    assertThat(store.display().releases().history(id)).containsExactlyInAnyOrder(rejection,
        new HistoryEntry(active.id(), "Released fixed"));
    final TicketDbo archived = store.tickets().find(id).orElseThrow();
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.TODO).build());
    assertThat(history(id).delivery()).isEqualTo(Delivery.UNKNOWN);
    assertThat(history(id).releases()).isEqualTo(shipped.releases());
  }

  @Test
  void requiresUniqueAcceptanceAndCompleteEvidenceAfterCheckoutChanges() throws IOException {
    final TicketDbo testing = store.beginManualTest(merge(create(), TESTED));
    final TicketId id = testing.id();
    final TicketDbo duplicate = release("duplicate");
    close(archiving(duplicate, TESTED));
    approve(release("approved"), testing);
    assertThat(history(id).releases()).hasSize(2).allMatch(Release::accepted);
    assertThat(history(id).delivery()).isEqualTo(Delivery.UNKNOWN);
    final Path candidate = archived(duplicate.id());
    final Path removed = Files.move(candidate, checkout.resolve("removed"));
    store.reconcileArchive();
    assertThat(history(id).delivery()).isEqualTo(Delivery.RELEASED);
    Files.move(removed, candidate);
    final EventFixture member = membership(duplicate.id(), id);
    final String saved = member.read();
    member.remove();
    store.refresh();
    assertIncomplete(id);
    open();
    store.reconcileArchive();
    assertIncomplete(id);
    member.write(saved);
    store.reconcileArchive();
    assertThat(history(id).releases()).hasSize(2);
    assertThat(history(id).incompleteReleaseHistory()).isFalse();
    member.write("broken");
    store.reconcileArchive();
    assertIncomplete(id);
    member.write(saved);
    store.refresh();
    assertThat(history(id).releases()).hasSize(2);
    assertThat(history(id).incompleteReleaseHistory()).isFalse();
  }

  @Test
  void failedArchiveEnumerationCannotCertifyDeliveryUntilThatScanRecovers() throws IOException {
    final TicketDbo testing = store.beginManualTest(merge(create(), TESTED));
    final TicketId id = testing.id();
    approve(release("approved"), testing);
    final Path broken = Files.createFile(archived(id).getParent().resolveSibling("2026-12"));
    store.reconcileArchive();
    assertIncomplete(id);
    store.reconcileActive();
    assertIncomplete(id);
    Files.delete(broken);
    store.reconcileArchive();
    assertThat(history(id).delivery()).isEqualTo(Delivery.RELEASED);
  }

  @Test
  void reloadsChangedMembershipWithIdenticalFileStampAndTracksReopenedCandidate()
      throws IOException {
    final TicketDbo testing = store.beginManualTest(merge(create(), TESTED));
    final TicketId id = testing.id();
    final TicketDbo candidate = release("approved");
    approve(candidate, testing);
    final EventFixture member = membership(candidate.id(), id);
    member.write(member.read());
    store.reconcileArchive();
    final TicketQueries pinned = new TicketQueries(store.display());
    final FileTime stamp = Files.getLastModifiedTime(member.log());
    final String log = Files.readString(member.log());
    final int commit = log.lastIndexOf(TESTED);
    Files.writeString(member.log(), log.substring(0, commit) + FIX
        + log.substring(commit + TESTED.length()));
    Files.setLastModifiedTime(member.log(), stamp);
    store.reloadTickets(true);
    final TicketHistory mismatch = new TicketQueries(store.display()).history(id);
    assertThat(mismatch.delivery()).isEqualTo(Delivery.UNKNOWN);
    assertThat(mismatch.releases()).singleElement().isEqualTo(
        new Release(candidate.id(), "approved", 1, FIX, Closure.RELEASE_ACCEPTED, true, false));
    assertThat(pinned.history(id).delivery()).isEqualTo(Delivery.RELEASED);
    final TicketDbo done = store.tickets().find(candidate.id()).orElseThrow();
    store.tickets().saveTicket(done.toBuilder().status(TicketStatus.TODO).build());
    assertThat(history(id).releases()).singleElement().isEqualTo(
        new Release(candidate.id(), "approved", 1, FIX, Closure.ACTIVE, false, false));
    assertThat(store.releases().history(id)).isEmpty();
  }

  private void assertIncomplete(TicketId id) {
    final TicketHistory result = new TicketQueries(store.display()).history(id);
    assertThat(result.releases()).singleElement().matches(Release::accepted);
    assertThat(result.incompleteReleaseHistory()).isTrue();
    assertThat(result.delivery()).isEqualTo(Delivery.UNKNOWN);
  }

  private EventFixture membership(TicketId candidate, TicketId id) {
    return at(archived(candidate).resolve("releaseMembers")
        .resolve(ReleaseMemberDbo.key(candidate, id).toString()).resolve("metadata.yml"));
  }

  private void approve(TicketDbo candidate, TicketDbo member) {
    final TicketDbo archiving = archiving(candidate,
        candidate.releaseCandidate().orElseThrow().commitId());
    store.releases().archiveMember(store.releases().members(candidate.id()).getFirst(), member);
    close(archiving);
  }

  private TicketDbo archiving(TicketDbo candidate, String commit) {
    store.releases().decide(candidate.id(), candidate.version(), true, commit);
    return step(store.tickets().find(candidate.id()).orElseThrow(), STEPS.ARCHIVING);
  }

  @Test
  void preservesOriginalTestsAfterGoalRetirementAndRework() {
    final TicketDbo first = store.beginManualTest(merge(create(), TESTED));
    final TicketId id = first.id();
    final UUID retired = record(first, TestResult.FAILED);
    store.goals().edit(id, retired, 0, "Changed after test");
    store.goals().delete(id, retired);
    final TicketDbo next = store.beginManualTest(merge(first, FIX));
    record(next, TestResult.PASSED);
    close(next);
    final TicketQueries queries = new TicketQueries(store);
    final List<TicketTests.Iteration> iterations = queries.tests(id).iterations();
    assertThat(iterations).extracting(TicketTests.Iteration::testedCommit)
        .containsExactly(Optional.of(TESTED), Optional.of(FIX));
    assertThat(iterations.getFirst().results()).singleElement().satisfies(result -> {
      assertThat(result.retired()).isTrue();
      assertThat(result.testedGoalText()).isEqualTo("Goal 1");
      assertThat(result.result()).isEqualTo(TestResult.FAILED);
      assertThat(result.comment()).isEqualTo("Feedback");
    });
    assertThat(queries.ticket(id).goals()).extracting(TicketQueries.Goal::text)
        .containsExactly("Goal 2");
    final TicketHistory history = history(id);
    assertThat(history.testing()).hasSize(2);
    assertThat(history.closure()).isEqualTo(Closure.COMPLETED);
    assertThat(history.delivery()).isEqualTo(Delivery.UNKNOWN);
    assertThat(history.transitions()).extracting(TicketHistory.Transition::version).isSorted();
  }

  @Test
  void requiresVerifiedRevertOfTheLastPublishedCommit() {
    final TicketDbo testing = store.beginManualTest(merge(create(), TESTED));
    final TicketId id = testing.id();
    record(testing, TestResult.FAILED);
    TestResolution.REVERT.queue(store, id, testing.version(), 1);
    final TicketDbo reverting = store.tickets().find(id).orElseThrow();
    final MergeRefs refs = new MergeRefs("ticket", TESTED, "test", TARGET, Optional.empty());
    store.merges().edit(id, TicketMergeDbo.key(id), merge -> merge.toBuilder()
        .inputs(Optional.of(refs)).verified(Optional.of(FIX)).build());
    assertThat(history(id).closure()).isEqualTo(Closure.ACTIVE);
    close(reverting);
    assertThat(history(id).closure()).isEqualTo(Closure.REVERTED);
    store.merges().edit(id, TicketMergeDbo.key(id),
        merge -> merge.toBuilder().verified(Optional.empty()).build());
    assertThat(history(id).closure()).isEqualTo(Closure.UNKNOWN);
  }

  private TicketDbo release(String tag) {
    return release(tag, TESTED);
  }

  private TicketDbo release(String tag, String commit) {
    final ReleaseCandidate release = new ReleaseCandidate(commit, "test", "deploy", tag);
    final TicketId id = store.tickets().newDraftId();
    final TicketDbo draft = store.tickets().createTicket(
        TicketDraft.release(release, id, CLOCK.instant(), ENGINE, ENGINE));
    store.releases().start(id, draft.version(),
        new MergeRefs("test", commit, "deploy", TARGET, Optional.of(tag)), commit::equals);
    return step(store.tickets().find(id).orElseThrow(), STEPS.AWAITING_ACCEPTANCE);
  }

  private TicketDbo step(TicketDbo ticket, TicketSubState step) {
    return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(step)).build());
  }

  private TicketDbo merge(TicketDbo ticket, String head) {
    final MergeRefs refs = new MergeRefs("ticket", SOURCE, "test", TARGET, Optional.empty());
    final TicketMergeDbo merge = new TicketMergeDbo(ticket.id(), TicketMergeDbo.key(ticket.id()),
        SOURCE, Optional.of(refs), Optional.of(head));
    return store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(STEPS.MERGING)).build(), merge);
  }

  private UUID record(TicketDbo ticket, TestResult result) {
    final int iteration = ticket.responseVersion();
    final UUID goal = store.goals().add(ticket.id(), 0, "human", "Goal " + iteration).id();
    store.testResponses().record(ticket.id(), goal, iteration, "human", result, "Feedback");
    return goal;
  }

  private void close(TicketDbo ticket) {
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build());
  }

  private TicketHistory history(TicketId id) {
    return new TicketQueries(store).history(id);
  }
}

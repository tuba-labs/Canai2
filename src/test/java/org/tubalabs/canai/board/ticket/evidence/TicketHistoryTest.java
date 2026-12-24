package org.tubalabs.canai.board.ticket.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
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
    final ReleaseCandidate release = new ReleaseCandidate(TESTED, "test", "deploy", tag);
    final TicketId id = store.tickets().newDraftId();
    final TicketDbo draft = store.tickets().createTicket(
        TicketDraft.release(release, id, CLOCK.instant(), ENGINE, ENGINE));
    store.releases().start(id, draft.version(),
        new MergeRefs("test", TESTED, "deploy", TARGET, Optional.of(tag)), TESTED::equals);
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

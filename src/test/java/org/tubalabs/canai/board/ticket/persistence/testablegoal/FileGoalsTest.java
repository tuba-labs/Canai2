package org.tubalabs.canai.board.ticket.persistence.testablegoal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

class FileGoalsTest extends TicketRepositoryFixture {
  @Test
  void approvesOnlyUnansweredActiveGoalsInTheDisplayedIteration() throws IOException {
    final TicketDbo initial = create();
    final TicketId id = initial.id();
    final TicketDbo test = store.tickets()
        .saveTicket(initial.toBuilder().status(TicketStatus.TEST).build());
    assertThat(store.testResponses().approveUnanswered(id, 1, "Tester")).isFalse();
    final UUID removed = store.goals().add(id, 0, "Tester", "Old goal").id();
    final UUID first = store.goals().add(id, 1, "Tester", "First").id();
    final UUID last = store.goals().add(id, 2, "Tester", "Last").id();
    assertThat(store.testResponses().approveUnanswered(id, 1, "Tester")).isTrue();
    store.goals().delete(id, removed);
    final TicketDbo returned = store.tickets()
        .saveTicket(test.toBuilder().status(TicketStatus.RUNNING).build());
    assertThatThrownBy(() -> store.testResponses().approveUnanswered(id, 1, "Tester"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.tickets().saveTicket(returned.toBuilder().status(TicketStatus.TEST).build());
    assertThatThrownBy(() -> store.testResponses().approveUnanswered(id, 1, "Tester"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.testResponses().forIteration(id, List.of(first, last), 2)).isEmpty();
    final TicketTestableGoalTestDbo failed = store.testResponses().record(id, first, 2, "Tester",
        TestResult.FAILED, "Missing output");
    store.testResponses().record(id, last, 2, "Tester", TestResult.NOT_TESTED, "Keep this");
    assertThat(store.testResponses().approveUnanswered(id, 2, "Reviewer")).isFalse();
    assertThat(store.testResponses().approveUnanswered(id, 2, "Other")).isFalse();
    open();
    assertThat(store.testResponses().find(id, first, 2)).contains(failed);
    assertThat(store.testResponses().find(id, removed, 2)).isEmpty();
    final TicketTestableGoalTestDbo passed = store.testResponses().find(id, last, 2).orElseThrow();
    assertThat(passed.result()).isEqualTo(TestResult.PASSED);
    assertThat(passed.testedByUserId()).isEqualTo("Reviewer");
    assertThat(passed.comment()).isEqualTo("Keep this");
    assertThat(passed.testedGoalText()).isEqualTo("Last");
    assertThat(store.testResponses().forIteration(id, List.of(removed, first, last), 1))
        .extracting(TicketTestableGoalTestDbo::testedByUserId).containsExactly("Tester", "Tester",
            "Tester");
  }

  @Test
  void recordsEachCycleIndependentlyAndRetainsTheTextThatWasTested() throws IOException {
    final TicketDbo initial = create();
    final TicketId id = initial.id();
    final TicketTestableGoalDbo later = store.goals().add(id, 20, "Codex", "Export succeeds.");
    final TicketTestableGoalDbo first = store.goals()
        .add(id, 10, "Petter", "File opens.\nExactly once.");
    final List<UUID> ids = List.of(first.id(), later.id());
    assertThat(store.goals().list(id, false)).containsExactly(first, later);
    final TicketDbo cycle = store.tickets()
        .saveTicket(initial.toBuilder().status(TicketStatus.TEST).build());
    assertThat(cycle.responseVersion()).isOne();
    assertThat(store.testResponses().forIteration(id, ids, 1)).isEmpty();
    store.testResponses()
        .record(id, first.id(), 1, "Petter", TestResult.BLOCKED, "Pending access.");
    final TicketTestableGoalTestDbo failed = store.testResponses().record(id, first.id(), 1,
        "Petter", TestResult.FAILED, "Opened twice.\r\nSee log.");
    final TicketTestableGoalTestDbo untested = store.testResponses().record(id, later.id(), 1,
        "Petter", TestResult.NOT_TESTED, "");
    assertThat(store.tickets().find(id)).contains(cycle);
    store.goals().edit(id, first.id(), 1, "Updated acceptance text");
    final TicketDbo returned = store.tickets()
        .saveTicket(cycle.toBuilder().status(TicketStatus.RUNNING).build());
    assertThatThrownBy(() -> store.testResponses().delete(id, later.id(), 1))
        .isInstanceOf(TicketOptimisticLockingException.class);
    final TicketDbo next = store.tickets()
        .saveTicket(returned.toBuilder().status(TicketStatus.TEST).build());
    assertThat(next.responseVersion()).isEqualTo(2);
    assertThat(store.testResponses().forIteration(id, ids, 2)).isEmpty();
    assertThatThrownBy(
        () -> store.testResponses().record(id, first.id(), 1, "System", TestResult.PASSED, ""))
        .isInstanceOf(TicketOptimisticLockingException.class);
    final TicketTestableGoalTestDbo passed = store.testResponses()
        .record(id, first.id(), 2, "Petter",
            TestResult.PASSED, "Checked manually.");
    assertThat(passed.testedGoalText()).isEqualTo("Updated acceptance text");
    assertThat(failed.testedGoalText()).isEqualTo(first.text());
    store.goals().delete(id, first.id());
    final TicketTestableGoalDbo unused = store.goals().add(id, 5, "System", "Removable");
    store.goals().delete(id, unused.id());
    open();
    assertThat(store.goals().find(id, unused.id())).isEmpty();
    assertThat(store.goals().find(id, first.id()).orElseThrow().archived()).isTrue();
    assertThat(store.goals().list(id, false)).containsExactly(later);
    assertThat(store.testResponses().history(id, ids)).containsExactlyInAnyOrder(failed, untested,
        passed);
    assertThat(store.testResponses().find(id, later.id(), 2)).isEmpty();
    assertThat(store.testResponses().forIteration(id, ids, 1)).containsExactlyInAnyOrder(failed,
        untested);
    assertThat(store.problems()).isEmpty();
  }
}

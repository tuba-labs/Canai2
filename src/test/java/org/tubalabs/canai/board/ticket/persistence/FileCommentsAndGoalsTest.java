package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

class FileCommentsAndGoalsTest extends TicketRepositoryFixture {
  @Test
  void preservesCommentTextAndCreationStateDuringSubsequentEdits() throws IOException {
    final TicketDbo running = store.tickets()
        .saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
            .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketId id = running.id();
    final String body = "  Line 1.\r\n\n\t- Line 2.\n";
    final TicketCommentDbo first = store.comments().add(id, "john@gmail.com", body);
    final TicketCommentDbo second = store.comments().add(id, "Codex", "Note");
    final Path comment = active(id).resolve("comments").resolve(first.id().toString());
    assertThat(Files.readString(comment.resolve("metadata.yml"))).doesNotContain("Line 1");
    assertThat(Files.readString(comment.resolve("body.md"))).isEqualTo(body);
    assertThat(store.tickets().find(id)).contains(running);
    store.tickets().saveTicket(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    open();
    assertThat(store.comments().find(id, first.id())).contains(first);
    assertThat(store.comments().list(id)).extracting(TicketCommentDbo::id)
        .containsExactlyElementsOf(List.of(first.id(), second.id()).stream().sorted().toList());
    final Path yaml = comment.resolve("metadata.yml");
    final String annotated = "# Retain this annotation\n" + Files.readString(yaml);
    Files.writeString(yaml, annotated);
    final TicketCommentDbo edited = store.comments().edit(id, first.id(), "new\nbody\n");
    assertThat(Files.readString(yaml)).isEqualTo(annotated);
    assertThat(edited).isEqualTo(first.toBuilder().content("new\nbody\n").build());
    assertThatThrownBy(() -> store.comments().add(id, "System\nbad", "a"))
        .isInstanceOf(IllegalArgumentException.class);
    store.comments().delete(id, first.id());
    assertThat(store.comments().list(id)).containsExactly(second);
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

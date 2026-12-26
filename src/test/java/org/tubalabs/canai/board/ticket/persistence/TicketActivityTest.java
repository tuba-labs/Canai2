package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketChange;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice.Kind;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.IdGenerator;

class TicketActivityTest extends TicketRepositoryFixture {
  @Test
  void keepsTiedRegistrationsThroughArchivalWithoutAnnouncingAnArchiveScan() throws IOException {
    final TicketDbo first = create();
    final TicketDbo second = create();
    final TicketGitRepoStorage pinned = store.display();
    store.tickets().saveTicket(second.toBuilder().status(TicketStatus.DONE).build());
    assertThat(store.displayNotices()).containsOnlyKeys(first.id(), second.id());
    atHour(1);
    assertThat(store.displayNotices()).containsOnlyKeys(first.id());
    store.history().allIds();
    assertThat(store.displayNotices()).containsOnlyKeys(first.id());
    final TicketDbo next = create();
    assertThat(store.displayNotices()).containsOnlyKeys(next.id());
    assertThat(pinned.displayNotices()).containsOnlyKeys(first.id(), second.id());
  }

  @Test
  void distinguishesFailedRetriesAtTheSameInstantAndReplaysOnlyImportantChanges()
      throws IOException {
    final TicketDbo draft = create();
    final TicketId id = draft.id();
    final TicketNotice created = store.displayNotices().get(id);
    assertThat(created.kind()).isEqualTo(Kind.REGISTERED);
    final TicketDbo ready = store.tickets().saveTicket(draft.toBuilder().ready(true).build());
    final TicketDbo held = store.tickets().saveTicket(ready.toBuilder().ready(false).build());
    final TicketDbo running = store.tickets().saveTicket(held.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketPromptRequestDbo paused = store.prompts().create(id, PromptType.DESIGN, ENGINE,
        "Design", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, paused.id(), false, "Paused",
        paused.timestamp(), Optional.empty(), Optional.empty(), Optional.empty())
        .toBuilder().paused(true).build());
    assertThat(store.displayNotices().get(id)).isEqualTo(created);

    // A paused exchange tied with the first failure would sort by random UUID for retry.
    atHour(1);
    final TicketPromptRequestDbo first = store.prompts().create(id, PromptType.DESIGN, ENGINE,
        "Design", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, first.id(), false, "Error",
        first.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final TicketNotice failure = store.displayNotices().get(id);
    assertThat(failure.kind()).isEqualTo(Kind.FAILED);
    store.retryExecution(id, running.version(), first.id());
    final TicketPromptRequestDbo retry = store.prompts().create(id, PromptType.DESIGN, ENGINE,
        "Retry", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, retry.id(), true, "Reply",
        retry.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    assertThat(store.displayNotices().get(id)).isEqualTo(failure);
    store.recordWorkFailure(new TicketWorkFailureDbo(id, retry.id(), "Failed again"));
    final TicketNotice second = store.displayNotices().get(id);
    assertThat(second.kind()).isEqualTo(Kind.FAILED);
    assertThat(second.at()).isEqualTo(failure.at());
    assertThat(second.sequence()).isGreaterThan(failure.sequence());
    store.comments().add(id, "User", "Later activity");
    open();
    assertThat(store.displayNotices().get(id)).isEqualTo(second);
  }

  @Test
  void commentEditsAndDeletionAdvanceActivityIndependentlyOfCoreVersion() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    assertThat(store.displayChange(id)).isEqualTo(TicketChange.CREATED);
    assertThat(store.lastActivity(id)).isEqualTo(ticket.created());
    atHour(1);
    final TicketCommentDbo comment = store.comments().add(id, "Author", "Note");
    assertThat(store.displayChange(id)).isEqualTo(TicketChange.COMMENT);
    assertThat(store.lastActivity(id)).isEqualTo(ticket.created().plusHours(1));
    atHour(2);
    store.comments().edit(id, comment.id(), "Updated note");
    assertThat(store.displayChange(id)).isEqualTo(TicketChange.COMMENT_EDIT);
    assertThat(store.lastActivity(id)).isEqualTo(ticket.created().plusHours(2));
    atHour(3);
    store.comments().delete(id, comment.id());
    assertThat(store.displayChange(id)).isEqualTo(TicketChange.COMMENT_DELETE);
    assertThat(store.lastActivity(id)).isEqualTo(ticket.created().plusHours(3));
    assertThat(store.metadata(id).version()).isEqualTo(ticket.version());
  }

  @Test
  void interviewAndExecutionActivitySurvivesRestartAndArchive() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final OffsetDateTime created = ticket.created();
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(id, running.version(), "Which?");
    final TicketNotice input = store.displayNotices().get(id);
    assertThat(input.kind()).isEqualTo(Kind.NEEDS_INPUT);
    atHour(1);
    final TicketInputDbo answered = store.input().answer(id, running.version(), round.id(), "Both");
    assertThat(store.lastActivity(id)).isEqualTo(created.plusHours(1));
    assertThat(store.displayNotices().get(id)).isEqualTo(input);
    atHour(2);
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.DESIGN, ENGINE,
        "Exact", Optional.empty());
    assertThat(store.lastActivity(id)).isEqualTo(created.plusHours(2));
    atHour(3);
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), false, "Error",
        created.plusHours(3), Optional.empty(), Optional.empty(), Optional.empty()));
    assertThat(store.lastActivity(id)).isEqualTo(created.plusHours(3));
    atHour(4);
    assertThatThrownBy(() -> store.input().answer(id, running.version(), round.id(), "Late"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.lastActivity(id)).isEqualTo(created.plusHours(3));
    store.design().saveDesign(id, "Design");
    atHour(5);
    store.design().saveDesign(id, "Design");
    assertThat(store.lastActivity(id)).isEqualTo(created.plusHours(4));
    assertThat(store.metadata(id).version()).isEqualTo(answered.ticketVersion());
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    open();
    assertThat(store.lastActivity(id)).isEqualTo(created.plusHours(5));
    assertThat(store.design().getDesignDocument(id)).contains("Design");
  }

  @Test
  void olderTicketsUseCreationAndCorruptActivityIsReported() throws IOException {
    final TicketDbo ticket = create();
    final Path file = active(ticket.id()).resolve("activity.yml");
    at(file).remove();
    assertThat(store.lastActivity(ticket.id())).isEqualTo(ticket.created());
    at(file).write("lastEdited: not-a-date");
    assertThat(store.problems()).anyMatch(problem -> problem.problemId().endsWith("activity.yml"));
    atHour(1);
    assertThatThrownBy(() -> store.design().saveDesign(ticket.id(), "Pending"))
        .isInstanceOf(TicketStorageException.class);
    assertThat(at(file).read()).contains("not-a-date");
    assertThat(store.design().getDesignDocument(ticket.id())).isEmpty();
  }

  private void atHour(int hour) throws IOException {
    store = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.offset(CLOCK, Duration.ofHours(hour)), () -> DEFAULTS);
  }
}

package org.tubalabs.canai.board.ticket.persistence.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class LegacyTicketInputTest extends TicketRepositoryFixture {
  @ParameterizedTest
  @EnumSource(State.class)
  void readsExistingRoundsAndConvertsThemOnlyOnMutation(State state) throws IOException {
    final TicketDbo ticket = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING).build());
    final UUID id = UUID.randomUUID();
    final Path dir = Files.createDirectories(active(ticket.id()).resolve("input")
        .resolve(id.toString()));
    final String metadata = """
        ticketId: "%s"
        id: "%s"
        sequence: 1
        ticketVersion: %d
        resumed: %s
        """.formatted(ticket.id(), id, ticket.version(), state == State.RESUMED);
    final String question = "Which targets?\n\n1. Windows\n2. Linux\r\n";
    final String answer = "Both targets.\n\nKeep the existing workflow.\r\n";
    at(dir.resolve("metadata.yml")).write(metadata);
    at(dir.resolve("question.md")).write(question);
    at(dir.resolve("answer.md")).write(state == State.AWAITING_ANSWERS ? "" : answer);
    final TicketInputDbo round = store.input().history(ticket.id()).getFirst();
    assertThat(round.state()).isEqualTo(state);
    assertThat(round.originatingExchange()).isEmpty();
    final TicketInputQuestionDbo old = store.inputQuestions().list(ticket.id(), id).getFirst();
    assertThat(old.question()).isEqualTo(question);
    assertThat(old.id()).isEqualTo(id);
    assertThat(old.answer()).isEqualTo(state == State.AWAITING_ANSWERS
        ? Optional.empty() : Optional.of(answer));
    assertThat(at(dir.resolve("metadata.yml")).read()).isEqualTo(metadata);
    assertThat(at(dir.resolve("questions")).exists()).isFalse();
    if (state == State.AWAITING_ANSWERS) {
      store.input().answer(ticket.id(), ticket.version(), id, answer);
    }
    if (state != State.RESUMED) {
      store.input().resume(ticket.id(), store.metadata(ticket.id()).version(), id);
      assertThat(at(dir.resolve("question.md")).exists()).isFalse();
      assertThat(at(dir.resolve("answer.md")).exists()).isFalse();
    }
    open();
    assertThat(store.input().current(ticket.id())).isEmpty();
    assertThat(store.input().history(ticket.id()).getFirst().state()).isEqualTo(State.RESUMED);
    assertThat(store.input().find(ticket.id(), id).orElseThrow().originatingExchange()).isEmpty();
    assertThat(store.inputQuestions().find(ticket.id(), id, id))
        .contains(old.toBuilder().answer(Optional.of(answer)).build());
    final TicketInputDbo next = store.input().request(ticket.id(), store.metadata(ticket.id()).version(),
        List.of("Follow-up?", "Any adjustments?"));
    assertThat(next.sequence()).isEqualTo(2);
  }
}

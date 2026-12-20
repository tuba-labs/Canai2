package org.tubalabs.canai.board.ticket.persistence.input;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;

@Tag("manual-integration")
class InputFilesystemIT extends TicketRepositoryFixture {
  @Test
  @EnabledOnOs(OS.WINDOWS)
  void interruptedSubmissionPreservesAnswersAndBlocksAnUnsafeResume() throws IOException {
    final TicketDbo ticket = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING).build());
    final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(),
        List.of("First?", "Second?"));
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket.id(), round.id());
    final Map<UUID, String> answers = Map.of(items.getFirst().id(), "First answer",
        items.getLast().id(), "Second answer");
    final Path dir = active(ticket.id()).resolve("input").resolve(round.id().toString());
    try (final FileInputStream lock = new FileInputStream(dir.resolve("metadata.yml").toFile())) {
      assertThat(lock.read()).isNotNegative();
      assertThatThrownBy(() -> store.input().answer(ticket.id(), ticket.version(), round.id(),
          answers)).isInstanceOf(TicketStorageException.class);
    }
    assertThat(store.display().inputQuestions().list(ticket.id(), round.id())).isEqualTo(items);
    open();
    assertThatThrownBy(() -> store.input().resume(ticket.id(), ticket.version(), round.id()))
        .isInstanceOf(TicketDataException.class);
    assertThat(store.problems()).anyMatch(problem -> problem.name().contains("Unfinished"));
    final Path journal = checkout.resolve(".canai/.ticket-work").resolve(ticket.id().value());
    final Path input = Path.of("input", round.id().toString());
    assertThat(Files.readString(journal.resolve("old").resolve(input).resolve("metadata.yml")))
        .contains("AWAITING_ANSWERS");
    assertThat(Files.readString(journal.resolve("old/ticket.yml"))).contains("ready: false");
    for (final Map.Entry<UUID, String> answer : answers.entrySet()) {
      final Path relative = Path.of("questions", answer.getKey().toString(), "answer.md");
      final Path staged = journal.resolve("new").resolve(input).resolve(relative);
      assertThat(Files.readString(Files.exists(staged) ? staged : dir.resolve(relative)))
          .isEqualTo(answer.getValue());
    }
  }
}

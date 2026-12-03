package org.tubalabs.canai.board.ticket.persistence.input;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.input.InputRoundFiles.Stored;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

@RequiredArgsConstructor
final class InputRoundWrites {
  private final TicketRecordStore board;
  private final InputRoundFiles rounds;
  private final ChildRecords<TicketInputQuestionDbo> questionRecords;

  void create(Path ticket, TicketInputDbo round, List<TicketInputQuestionDbo> questions)
      throws IOException {
    final Path dir = rounds.directory(ticket, round.id());
    try (final TicketWrite write = board.writes().begin(round.ticketId(), dir)) {
      rounds.document().stage(write.content(), round, Optional.empty());
      for (final TicketInputQuestionDbo question : questions) {
        questionRecords.stage(write, question, Optional.empty());
      }
      write.create();
    }
  }

  TicketInputDbo update(Path ticket, Stored before, TicketInputDbo round,
      List<TicketInputQuestionDbo> questions, UnaryOperator<TicketInputQuestionDbo> edit)
      throws IOException {
    final Path dir = rounds.directory(ticket, round.id());
    try (final TicketWrite write = board.writes().begin(round.ticketId(), dir)) {
      rounds.document().stage(write.content(), round, Optional.of(before.round()));
      for (final TicketInputQuestionDbo question : questions) {
        final TicketInputQuestionDbo updated = edit.apply(question);
        if (before.legacy() || !updated.equals(question)) {
          questionRecords.stage(write, updated, before.legacy() ? Optional.empty()
              : Optional.of(question));
        }
      }
      if (before.legacy()) {
        write.remove(LegacyInput.QUESTION);
        write.remove(LegacyInput.ANSWER);
      }
      write.update();
    }
    return round;
  }
}

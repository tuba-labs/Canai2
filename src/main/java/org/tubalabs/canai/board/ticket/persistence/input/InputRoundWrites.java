package org.tubalabs.canai.board.ticket.persistence.input;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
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

  TicketInputDbo create(Path ticket, TicketInputDbo round, List<TicketInputQuestionDbo> questions)
      throws IOException {
    final Path dir = rounds.directory(ticket, round.id());
    try (final TicketWrite write = board.writes().begin(round.ticketId(), ticket)) {
      final long version = board.stageReadiness(write, ticket, false);
      board.timeLog().stage(write, round.ticketId(), version, round.requestedAt().orElseThrow(),
          Phase.NEEDS_INPUT);
      final TicketInputDbo requested = round.toBuilder().ticketVersion(version).build();
      rounds.document().stage(write.at(dir), requested, Optional.empty());
      for (final TicketInputQuestionDbo question : questions) {
        questionRecords.document().stage(write.at(questionRecords.directory(dir, question.id())),
            question, Optional.empty());
      }
      write.update();
      return requested;
    }
  }

  TicketInputDbo update(Path ticket, Stored before, TicketInputDbo round,
      List<TicketInputQuestionDbo> questions, UnaryOperator<TicketInputQuestionDbo> edit,
      RelatedFiles related) throws IOException {
    final Path dir = rounds.directory(ticket, round.id());
    try (final TicketWrite write = board.writes().begin(round.ticketId(), ticket)) {
      final long version = board.stageReadiness(write, ticket, round.readyToResume());
      if (round.state() == TicketInputDbo.State.RESUMED) {
        board.timeLog().stage(write, round.ticketId(), version, round.resumedAt().orElseThrow(),
            Phase.WORKING);
      }
      final TicketInputDbo updatedRound = round.toBuilder().ticketVersion(version).build();
      final TicketWrite.Staged header = write.at(dir);
      rounds.document().stage(header, updatedRound, Optional.of(before.round()));
      for (final TicketInputQuestionDbo question : questions) {
        final TicketInputQuestionDbo updated = edit.apply(question);
        if (before.legacy() || !updated.equals(question)) {
          questionRecords.document().stage(write.at(questionRecords.directory(dir, question.id())),
              updated, before.legacy() ? Optional.empty() : Optional.of(question));
        }
      }
      if (before.legacy()) {
        header.remove(LegacyInput.QUESTION);
        header.remove(LegacyInput.ANSWER);
      }
      related.stage(write);
      write.update();
      return updatedRound;
    }
  }

  @FunctionalInterface
  interface RelatedFiles {
    void stage(TicketWrite write) throws IOException;
  }
}

package org.tubalabs.canai.board.ticket.persistence.input;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionService;
import org.tubalabs.canai.board.ticket.persistence.input.InputRoundFiles.Stored;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

@RequiredArgsConstructor
final class FileInputQuestions implements TicketInputQuestionService {
  private final TicketRecordStore board;
  private final InputRoundFiles rounds;
  private final ChildRecords<TicketInputQuestionDbo> records;

  @Override
  public Optional<TicketInputQuestionDbo> find(TicketId ticket, UUID round, UUID question) {
    return board.readAt(ticket, path -> {
      final Path dir = rounds.directory(path, round);
      final Path child = records.directory(dir, question);
      if (board.read(child, () -> board.files().directory(child))) {
        return Optional.of(board.read(child, () -> read(ticket, round, child)));
      }
      return round.equals(question) ? rounds.find(path, round).filter(Stored::legacy)
          .map(stored -> legacy(dir, stored.round())) : Optional.empty();
    });
  }

  @Override
  public List<TicketInputQuestionDbo> list(TicketId ticket, UUID round) {
    return board.readAt(ticket, path -> rounds.find(path, round)
        .map(stored -> list(path, stored)).orElse(List.of()));
  }

  List<TicketInputQuestionDbo> list(Path ticket, Stored stored) {
    final TicketInputDbo round = stored.round();
    final Path dir = rounds.directory(ticket, round.id());
    if (stored.legacy()) {
      return List.of(legacy(dir, round));
    }
    final Path parent = dir.resolve(records.document().folder());
    return board.read(parent, () -> {
      final List<TicketInputQuestionDbo> questions = new ArrayList<>();
      for (final Path child : board.files().entries(parent)) {
        questions.add(board.read(child, () -> read(round.ticketId(), round.id(), child)));
      }
      questions.sort(Comparator.comparingInt(TicketInputQuestionDbo::position));
      if (questions.size() != round.questionCount()) {
        throw new IOException("Interview round has missing or extra questions.");
      }
      for (int index = 0; index < questions.size(); index++) {
        if (questions.get(index).position() != index + 1) {
          throw new IOException("Interview questions have inconsistent positions.");
        }
      }
      final boolean complete = questions.stream().allMatch(question -> question.answer().isPresent());
      if (complete != (round.state() != State.AWAITING_ANSWERS)) {
        throw new IOException("Interview answers are inconsistent with the submission state.");
      }
      return List.copyOf(questions);
    });
  }

  private TicketInputQuestionDbo legacy(Path dir, TicketInputDbo round) {
    return board.read(dir, () -> LegacyInput.question(board.files(), dir, round));
  }

  private TicketInputQuestionDbo read(TicketId ticket, UUID round, Path child) throws IOException {
    final TicketInputQuestionDbo question = records.read(ticket, child);
    if (!round.equals(question.roundId())) {
      throw new IOException("Interview question belongs to a different round.");
    }
    return question;
  }
}

package org.tubalabs.canai.board.ticket.persistence.input;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

/** Reads the original single-question format when an old round is opened or migrated. */
public final class LegacyInput {
  static final String QUESTION = "question.md";
  static final String ANSWER = "answer.md";

  private LegacyInput() {
  }

  public static TicketInputDbo round(TicketFiles files, Path dir, ObjectNode fields, String questionFolder)
      throws IOException {
    final Header header = TicketYaml.bind(fields, Header.class);
    if (files.occupied(dir.resolve(questionFolder))) {
      throw new IOException("Interview contains both legacy and structured questions.");
    }
    files.requireFile(dir.resolve(QUESTION));
    final boolean answered = files.fileAttributes(dir.resolve(ANSWER)).size() > 0;
    if (header.resumed() && !answered) {
      throw new IOException("A resumed interview is missing its answer.");
    }
    final State waiting = answered ? State.ANSWERED : State.AWAITING_ANSWERS;
    return new TicketInputDbo(header.ticketId(), header.id(), header.sequence(),
        header.ticketVersion(), header.step(), 1, header.resumed() ? State.RESUMED : waiting);
  }

  static TicketInputQuestionDbo question(TicketFiles files, Path dir, TicketInputDbo round)
      throws IOException {
    final Optional<String> answer = round.state() == State.AWAITING_ANSWERS
        ? Optional.empty() : Optional.of(files.text(dir.resolve(ANSWER)));
    return new TicketInputQuestionDbo(round.ticketId(), round.id(), round.id(), 1,
        files.text(dir.resolve(QUESTION)), InputQuestion.Type.TEXT, Optional.empty(),
        Optional.empty(), false, answer, Optional.empty());
  }

  private record Header(@NonNull TicketId ticketId, @NonNull UUID id, long sequence,
                        long ticketVersion, @NonNull Optional<TicketSubState> step,
                        boolean resumed) {
  }
}

package org.tubalabs.canai.board.ticket.input;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** Manages interview rounds within the ticket's current running step. */
public interface TicketInputService {
  Optional<TicketInputDbo> current(TicketId ticket);

  Optional<TicketInputDbo> find(TicketId ticket, UUID round);

  /** Returns round headers, oldest first, including previously resumed rounds. */
  List<TicketInputDbo> history(TicketId ticket);

  /** Reads headers and their ordered questions together for an interview transcript. */
  List<Round> transcript(TicketId ticket);

  record Round(TicketInputDbo header, List<TicketInputQuestionDbo> questions) {
    public Round {
      questions = List.copyOf(questions);
    }
  }

  TicketInputDbo request(TicketId ticket, long version, List<String> questions);

  default TicketInputDbo request(TicketId ticket, long version, String question) {
    return request(ticket, version, List.of(question));
  }

  /** Submits exactly one answer per question ID in a single write. */
  TicketInputDbo answer(TicketId ticket, long version, UUID round, Map<UUID, String> answers);

  /** Accepts a single answer only for a single-question round. */
  TicketInputDbo answer(TicketId ticket, long version, UUID round, String answer);

  TicketInputDbo resume(TicketId ticket, long version, UUID round);
}

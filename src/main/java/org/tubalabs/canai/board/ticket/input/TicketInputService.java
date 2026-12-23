package org.tubalabs.canai.board.ticket.input;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;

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

    public long unansweredCount() {
      return questions.stream().filter(question -> question.answer().isEmpty()).count();
    }
  }

  TicketInputDbo reviewYolo(TicketId ticket, long version, String text, UUID plan);

  TicketInputDbo reviewMaintenance(TicketId ticket, long version, String text, UUID plan,
      Scope scope);

  TicketInputDbo requestQuestions(TicketId ticket, long version, List<InputQuestion> questions,
      Optional<UUID> originatingExchange, Optional<String> source, Optional<String> target);

  default TicketInputDbo request(TicketId ticket, long version, List<String> questions,
      Optional<UUID> originatingExchange, Optional<String> source, Optional<String> target) {
    return requestQuestions(ticket, version, questions.stream().map(InputQuestion::new).toList(),
        originatingExchange, source, target);
  }

  default TicketInputDbo request(TicketId ticket, long version, List<String> questions,
      Optional<UUID> originatingExchange) {
    return request(ticket, version, questions, originatingExchange, Optional.empty(),
        Optional.empty());
  }

  default TicketInputDbo request(TicketId ticket, long version, List<String> questions) {
    return request(ticket, version, questions, Optional.empty());
  }

  default TicketInputDbo request(TicketId ticket, long version, String question) {
    return request(ticket, version, List.of(question));
  }

  /** Submits exactly one answer per question ID in a single write. */
  TicketInputDbo answer(TicketId ticket, long version, UUID round, Map<UUID, String> answers);

  /** Accepts a single answer only for a single-question round. */
  TicketInputDbo answer(TicketId ticket, long version, UUID round, String answer);

  /** Saves or edits one answer until the round resumes. The last answer queues the step. */
  TicketInputDbo saveAnswer(TicketId ticket, long version, UUID round, Answer answer);

  record Answer(UUID questionId, String text, String comment, String userId,
                List<TicketAttachmentUpload> uploads, boolean skipped) {
    public Answer(UUID questionId, String text, String comment, String userId,
        List<TicketAttachmentUpload> uploads) {
      this(questionId, text, comment, userId, uploads, InputQuestion.SKIPPED.equals(text));
    }

    public Answer(UUID questionId, String text, String userId,
        List<TicketAttachmentUpload> uploads) {
      this(questionId, text, "", userId, uploads);
    }

    public Answer {
      uploads = List.copyOf(uploads);
    }
  }

  TicketInputDbo resume(TicketId ticket, long version, UUID round);
}

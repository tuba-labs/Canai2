package org.tubalabs.canai.board.ticket.advice;

import java.util.NoSuchElementException;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;

/** Resolve identity and evidence together under the ticket lock. */
public record BlockerContext(TicketGitRepoStorage store, AdviceSubject subject) {
  public String current() {
    final TicketId id = subject.ticketId();
    final Optional<TicketCancellationDbo> cleanup = store.cancellations().current(id);
    final TicketDiagnostics diagnostics = new TicketDiagnostics(store);
    if (cleanup.isPresent()) {
      final TicketCancellationDbo job = cleanup.filter(TicketCancellationDbo::failed)
          .filter(item -> subject.question().isEmpty()
              && item.exchange().orElseThrow().equals(subject.reference())).orElseThrow();
      return diagnostics.cleanup(job).orElseThrow().shareText() + "\n" + job.explanation();
    }
    final TicketBlocker blocker = store.blocker(id)
        .filter(item -> item.reference().equals(subject.reference()))
        .filter(item -> (item.kind() == Kind.INTERVIEW) == subject.question().isPresent())
        .orElseThrow(() -> new NoSuchElementException("This blocker changed."));
    if (blocker.kind() == Kind.INTERVIEW) {
      final TicketInputQuestionDbo question = store.inputQuestions()
          .find(id, subject.reference(), subject.question().orElseThrow()).orElseThrow();
      return """
          Canai interview. Save answer records a human decision. Skip question delegates
          judgment to the worker. The last answer queues resumption. Saved answers remain
          editable until work resumes. Advice is separate from these actions.
          Question
          """ + question.question()
          + question.answer().map(text -> "\nSaved answer: " + text).orElse("");
    }
    final TicketMetadata ticket = store.metadata(id);
    final String detail = blocker.kind() == Kind.INVALID_REPLY
        ? store.prompts().invalidReply(id, subject.reference())
            .map(TicketInvalidReplyDbo::reason).orElse("")
        : store.executionExplanation(id, subject.reference()).orElse("");
    return diagnostics.explain(ticket, blocker).orElseThrow().shareText() + "\n" + detail;
  }
}

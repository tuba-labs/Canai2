package org.tubalabs.canai.http.ticket;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;

record TicketCancellationView(TicketCancellationDbo job, String prompt, String reply) {
  static Optional<TicketCancellationView> find(TicketGitRepoStorage store, TicketId id) {
    return store.cancellations().current(id).map(job -> {
      if (!job.failed()) {
        return new TicketCancellationView(job, "", "");
      }
      final String prompt = job.exchange().flatMap(exchange -> store.prompts().find(id, exchange))
          .map(TicketPromptRequestDbo::message).orElse("");
      final String reply = job.exchange()
          .flatMap(exchange -> store.promptResponses().find(id, exchange))
          .map(TicketPromptResponseDbo::message).orElse("");
      return new TicketCancellationView(job, prompt, reply);
    });
  }

  public boolean canceled() {
    return job.state() == State.CANCELED;
  }
}

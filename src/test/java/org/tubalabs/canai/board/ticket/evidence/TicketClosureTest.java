package org.tubalabs.canai.board.ticket.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

class TicketClosureTest extends TicketRepositoryFixture {
  private static final TicketSubState DESIGN = TicketStatus.RUNNING.substate().DESIGNING;

  @Test
  void matchesCanceledRecordToTheClosingVersionAndResetsOnReopen() {
    final TicketDbo ticket = running();
    final TicketId id = ticket.id();
    final UUID round = store.input().request(id, ticket.version(), "Question?").id();
    store.cancellations().request(id, ticket.version(), round, "Reviewer");
    final TicketCancellationDbo queued = store.cancellations().current(id).orElseThrow();
    final TicketPromptRequestDbo request = store.cancellations().claim(queued, ENGINE,
        new RenderedPrompt(PromptType.CANCEL, "private prompt", null)).orElseThrow();
    respond(request);
    store.cancellations().complete(request, new PromptReply.Cancellation("canceled",
        "Private cleanup report", List.of(), "deleted", "absent"));
    final TicketQueries queries = new TicketQueries(store);
    assertThat(queries.ticket(id).summary().closure()).isEqualTo(Closure.CANCELED);
    assertThat(queries.history(id).toString()).doesNotContain("Private", request.id().toString());
    final TicketDbo reopened = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.TODO).build());
    assertThat(queries.history(id).closure()).isEqualTo(Closure.ACTIVE);
    store.tickets().saveTicket(reopened.toBuilder().status(TicketStatus.DONE).build());
    assertThat(queries.history(id).closure()).isEqualTo(Closure.UNKNOWN);
  }

  @Test
  void exposesFailedStepWithoutItsExchange() {
    final TicketDbo ticket = running();
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.DESIGN, ENGINE,
        "private prompt", Optional.empty());
    respond(request);
    store.prompts().recordInvalidReply(
        new TicketInvalidReplyDbo(id, request.id(), ticket.version(), "private error"));
    store.archiveInvalidReply(id, ticket.version(), request.id());
    final TicketHistory history = new TicketQueries(store).history(id);
    assertThat(history.closure()).isEqualTo(Closure.ARCHIVED_FAILURE);
    assertThat(history.transitions().getLast().failedStep()).contains(DESIGN);
    assertThat(history.toString()).doesNotContain("private", request.id().toString());
  }

  private TicketDbo running() {
    return store.tickets().saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(DESIGN)).build());
  }

  private void respond(TicketPromptRequestDbo request) {
    store.promptResponses().record(new TicketPromptResponseDbo(request.ticketId(), request.id(),
        true, "private response", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));
  }
}

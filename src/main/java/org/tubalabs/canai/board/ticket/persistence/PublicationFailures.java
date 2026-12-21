package org.tubalabs.canai.board.ticket.persistence;

import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPublicationDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

public record PublicationFailures(ChildRecords<TicketPublicationDbo> records) {
  public UUID latest(TicketId ticket, UUID exchange) {
    return records.requireAll(ticket).stream().filter(item -> item.exchange().equals(exchange))
        .max(Comparator.comparingLong(TicketPublicationDbo::ticketVersion))
        .map(TicketPublicationDbo::id).orElse(exchange);
  }

  public UUID exchange(TicketId ticket, UUID attempt) {
    return records.find(ticket, attempt).map(TicketPublicationDbo::exchange).orElse(attempt);
  }

  TicketRetryDbo queue(TicketPublicationDbo failure, PromptType type) {
    final TicketRecordStore board = records.board();
    return board.at(failure.ticketId(), dir -> {
      if (failure.retry().isPresent()) {
        return failure.retry().orElseThrow();
      }
      try (final TicketWrite write = board.writes().begin(failure.ticketId(), dir)) {
        final long version = board.stageReadiness(write, dir, true);
        final TicketRetryDbo retry = new TicketRetryDbo(failure.ticketId(), failure.id(),
            version, type, board.now(), Optional.empty());
        records.stage(write, failure.toBuilder().retry(Optional.of(retry)).build(),
            Optional.of(failure));
        write.update();
        return retry;
      }
    });
  }

  public void failed(TicketRetryDbo request, TicketDiagnosticDbo diagnostic, Kind kind,
      String explanation, Optional<Integer> automatic) {
    final TicketId ticket = request.ticketId();
    final TicketRecordStore board = records.board();
    board.at(ticket, dir -> {
      if (!ticket.equals(diagnostic.ticketId())
          || board.metadata(dir).version() != request.ticketVersion()) {
        throw new TicketOptimisticLockingException("The publication retry changed.");
      }
      final UUID exchange = exchange(ticket, request.id());
      final UUID id = UUID.randomUUID();
      try (final TicketWrite write = board.writes().begin(ticket, dir)) {
        final long version = board.stageReadiness(write, dir, automatic.isPresent());
        final Optional<TicketRetryDbo> retry = automatic.map(number -> new TicketRetryDbo(ticket,
            id, version, request.operation(), board.now(), automatic));
        records.stage(write, new TicketPublicationDbo(ticket, id, exchange, request.ticketVersion(),
            diagnostic.toBuilder().id(id).build(), kind, explanation, retry), Optional.empty());
        if (retry.isEmpty()) {
          board.timeLog().stage(write, ticket, version, board.now(), Phase.PAUSED);
        }
        write.update();
      }
      if (automatic.isEmpty()) {
        board.workflowChanged(new TicketWorkflowChange.Failure(ticket, id));
      }
      return null;
    });
  }
}

package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestReadiness;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo.Phase;

public record MaintenanceResults(TicketGitRepoStorage store) {
  TicketDbo accept(TicketDbo current) {
    final MaintenanceEventDbo proof = verified(current.metadata()).orElseThrow(() ->
        new TicketOptimisticLockingException("The verification record is missing."));
    return store.advanceMaintenance(current.toBuilder().status(TicketStatus.DONE).build(),
        proof.planId(), Phase.ACCEPTED, "Human acceptance of iteration " + proof.iteration());
  }

  public boolean accepted(TicketMetadata ticket) {
    return ticket.status() == TicketStatus.DONE && ticket.responseVersion() > 0
        && ManualTestReadiness.check(store, ticket) == ManualTestReadiness.PASSED
        && verified(ticket).filter(proof -> store.maintenanceEvents().requireAll(ticket.id())
            .stream().anyMatch(event -> event.phase() == Phase.ACCEPTED
                && event.planId().equals(proof.planId()) && event.version() > proof.version()
                && event.version() == ticket.version()
                && event.iteration() == ticket.responseVersion())).isPresent();
  }

  private Optional<MaintenanceEventDbo> verified(TicketMetadata ticket) {
    final List<MaintenanceEventDbo> events = store.maintenanceEvents().requireAll(ticket.id());
    return events.stream().filter(event -> event.phase() == Phase.VERIFIED
        && event.iteration() == ticket.responseVersion() && event.version() <= ticket.version())
        .filter(proof -> events.stream().anyMatch(event -> event.phase() == Phase.APPLIED
            && event.planId().equals(proof.planId()) && event.version() < proof.version()))
        .findFirst();
  }
}

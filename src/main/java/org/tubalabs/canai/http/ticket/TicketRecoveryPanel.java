package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Optional;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.recovery.RecoveryFailure;
import org.tubalabs.canai.board.ticket.recovery.RecoveryRequest;
import org.tubalabs.canai.board.ticket.recovery.RecoveryStatus;
import org.tubalabs.canai.board.ticket.recovery.TicketRecoveryDbo;

record TicketRecoveryPanel(TicketGitRepoStorage store, TicketDbo ticket) {
  void show(ModelAndView view) {
    final List<TicketRecoveryDbo> history = store.recoveries().history(ticket.id());
    final Optional<RecoveryFailure> current = RecoveryFailure.current(store, ticket.metadata());
    final Optional<RecoveryStatus> status = current.flatMap(failure ->
        store.recoveries().latest(ticket.id(), failure.attempt()));
    view.addObject("recoveryHistory", history.stream()
        .filter(link -> status.map(item -> !item.link().equals(link)).orElse(true)).toList());
    status.ifPresent(item -> view.addObject("recoveryStatus", item));
    current.ifPresent(failure -> {
      if (failure.diagnostic().isEmpty() && ticket.releaseCandidate().isPresent()) {
        view.addObject("releaseFailure", failure.kind().name());
      }
      if (status.isEmpty() || status.get().replaceable()) {
        final int previous = status.map(item -> item.link().request().previous() + 1).orElse(0);
        view.addObject("recoveryRequest", new RecoveryRequest(ticket.id(), ticket.version(),
            failure.attempt(), previous).reference());
      }
    });
  }
}

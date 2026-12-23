package org.tubalabs.canai.http.ticket;

import java.util.List;
import java.util.Optional;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.recovery.RecoveryFailure;
import org.tubalabs.canai.board.ticket.recovery.RecoveryStatus;
import org.tubalabs.canai.board.ticket.recovery.TicketRecoveryDbo;
import org.tubalabs.canai.http.TicketRecoveryView;

record TicketRecoveryPanel(TicketGitRepoStorage store, TicketDbo ticket) {
  void show(ModelAndView view) {
    final List<TicketRecoveryDbo> history = store.recoveries().history(ticket.id());
    final Optional<RecoveryFailure> current = RecoveryFailure.current(store, ticket.metadata());
    final Optional<TicketRecoveryView> recovery = current.map(failure ->
        TicketRecoveryView.read(store, ticket.metadata(), failure.attempt()));
    final Optional<RecoveryStatus> status = recovery.flatMap(TicketRecoveryView::status);
    view.addObject("recoveryHistory", history.stream()
        .filter(link -> status.map(item -> !item.link().equals(link)).orElse(true)).toList());
    status.ifPresent(item -> view.addObject("recoveryStatus", item));
    recovery.flatMap(TicketRecoveryView::request)
        .ifPresent(request -> view.addObject("recoveryRequest", request));
    current.ifPresent(failure -> {
      if (failure.diagnostic().isEmpty() && ticket.releaseCandidate().isPresent()) {
        view.addObject("releaseFailure", failure.kind().name());
      }
    });
  }
}

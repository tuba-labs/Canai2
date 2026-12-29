package org.tubalabs.canai.app.ticket.execution;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.With;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;

record TicketExecution(BoardBaseDbo board, TicketGitRepoStorage store, TicketLeaseDbo lease,
                       Optional<AgentClient> service, Optional<Result> recovered,
                       @With TicketPreparation preparation, @With boolean leaveWorkOpen) {
  TicketExecution(BoardBaseDbo board, TicketGitRepoStorage store, TicketLeaseDbo lease,
      Optional<AgentClient> service, Optional<Result> recovered) {
    this(board, store, lease, service, recovered, new TicketPreparation(new PreparationTimer()),
        false);
  }

  PreparationTimer timer() {
    return preparation.timer();
  }

  TicketExecution(BoardBaseDbo board, TicketGitRepoStorage store, TicketLeaseDbo lease) {
    this(board, store, lease, Optional.empty(), Optional.empty());
  }

  TicketId id() {
    return lease.ticketId();
  }

  TicketDbo ticket() {
    return store.tickets().find(id()).orElseThrow();
  }

  <T> T owned(IoSupplier<T> change) {
    return store.readConsistently(id(), () -> {
      store.leases().check(lease);
      return change.get();
    });
  }

  void track(ProcessHandle process, Duration timeout) {
    store.leases().track(lease, process, timeout);
  }

  void record(TicketPromptResponseDbo response) {
    record(response, Optional.empty());
  }

  void record(TicketPromptResponseDbo response, Optional<TicketDiagnosticDbo> diagnostic) {
    record(response, diagnostic, List.of());
  }

  void record(TicketPromptResponseDbo response, Optional<TicketDiagnosticDbo> diagnostic,
      List<ActivityInterval> intervals) {
    owned(() -> {
      store.promptResponses().record(response, diagnostic, intervals);
      return null;
    });
  }

  static void checkInterrupted() {
    if (Thread.currentThread().isInterrupted()) {
      throw new AgentException("Ticket execution interrupted.");
    }
  }
}

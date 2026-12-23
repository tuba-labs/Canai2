package org.tubalabs.canai.app.ticket.execution;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.RunSubmission;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo.AgentRun;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;

/** The reservation precedes submission, including a lost or ambiguous start acknowledgement. */
@Slf4j
record TicketAgentTurn(TicketExecution execution, TicketPromptRequestDbo request,
                       AttemptDiagnostics attempt, AgentClient client) {
  static Optional<TicketAgentTurn> managed(TicketExecution execution,
      TicketPromptRequestDbo request, AttemptDiagnostics attempt) {
    return switch (request.type()) {
      case CODE_HEALTH, DREAMING, DESIGN, TEST_FEATURE, IMPLEMENTATION, IMPLEMENTATION_RESUME,
          MICRO_IMPLEMENTATION, MERGE, MERGE_RESUME, REVERT, REVERT_RESUME,
          MAINTENANCE_PLAN, MAINTENANCE_VERIFY, YOLO_PLAN, YOLO_EXECUTE -> execution.service()
              .filter(client -> !request.type().integratesTesting()
                  || execution.lease().agent().isPresent() || client.testingTools())
              .map(client -> new TicketAgentTurn(execution, request, attempt, client));
      // Maintenance execution has already spent its single-use permit. Repair holds build state.
      default -> Optional.empty();
    };
  }

  Optional<AgentRun> pending() {
    return execution.lease().agent().filter(run -> run.exchange().equals(request.id()));
  }

  Supplier<HarnessRun> start(HarnessRequest invocation, Duration timeout) {
    return () -> {
      final RunSubmission submission =
          RunSubmission.of(execution.board(), request, invocation, timeout);
      final AgentRun reservation = new AgentRun(request.id(), execution.ticket().version(),
          timeout.toMillis(), attempt.source(), attempt.target());
      execution.preparation().record(execution, request, Optional.empty());
      execution.store().leases().reserve(execution.lease(), reservation);
      return client.submit(submission);
    };
  }

  void recorded() {
    final boolean reserved = execution.owned(() -> {
      final Optional<AgentRun> current = execution.store().leases().current(execution.id())
          .flatMap(lease -> lease.agent());
      if (current.isEmpty()) {
        return false;
      }
      if (!current.get().exchange().equals(request.id())
          || execution.store().promptResponses().find(execution.id(), request.id()).isEmpty()) {
        throw new TicketOptimisticLockingException("Agent response not recorded.");
      }
      execution.store().leases().recorded(execution.lease(), request.id());
      return true;
    });
    if (reserved) {
      try {
        client.acknowledge(request.id());
      } catch (final RuntimeException unavailable) {
        log.warn("Agent acknowledgement pending for {}", request.id());
      }
    }
  }
}

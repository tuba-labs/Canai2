package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
class BoardTicketWorkflow {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  private final BoardBaseService boards;
  private final TicketMaintenance maintenance;
  private final TicketYolo yolo;
  private final TicketDreaming dreaming;
  private final TicketHealth health;
  private final TicketDesign design;
  private final TicketFeatureTest featureTest;
  private final TicketImplementation implementation;
  private final BoardTicketCancellation cancellation;
  private final TicketIntegration integration;
  private final ReleasePreparation preparation;
  private final TicketWorkspace workspaces;
  private final DependencyGate dependencies;
  private final TicketRepairWorker repairs;
  private final TicketStepAttempts attempts;

  Optional<TicketLeaseDbo> claim(TicketWorkCandidate candidate, UUID instance) {
    synchronized (candidate.store().dependencies()) {
      if (!candidate.repair()
          && !dependencies.snapshot(candidate.board(), candidate.store())
          .check(candidate.ticket()).allowed()) {
        return Optional.empty();
      }
      return candidate.store().releases().claim(candidate.ticket(), instance, candidate.cutoff());
    }
  }

  void recover(TicketExecution execution, TicketMetadata expected) throws IOException {
    final Optional<Result> result = attempts.recover(execution);
    if (result.isEmpty()) {
      return;
    }
    if (expected.type() == TicketType.YOLO) {
      yolo.finish(execution, result.orElseThrow());
      return;
    }
    run(new TicketExecution(execution.board(), execution.store(), execution.lease(),
        execution.service(), result), expected);
  }

  void run(TicketExecution execution, TicketMetadata expected) throws IOException {
    TicketExecution.checkInterrupted();
    if (execution.ticket().version() != expected.version() || repairs.process(execution)) {
      return;
    }
    if (expected.status() == TicketStatus.RUNNING && execution.recovered().isEmpty()) {
      final Optional<TicketRetryDbo> guided = execution.store().currentRetry(expected.id())
          .filter(retry -> retry.guidance().isPresent());
      if (guided.isPresent()) {
        final Optional<Result> result = attempts.guided(execution, guided.orElseThrow());
        if (result.isPresent()) {
          run(new TicketExecution(execution.board(), execution.store(), execution.lease(),
              execution.service(), result), execution.ticket().metadata());
        }
        return;
      }
      if (!expected.ready() && interruptedCorrection(execution)) {
        return;
      }
    }
    final Path board = boards.checkoutDirectory(execution.board());
    final TicketDbo ticket;
    final Optional<Checkout> checkout;
    final Optional<Source> source;
    synchronized (execution.store().dependencies()) {
      final DependencyGate.Snapshot snapshot =
          dependencies.snapshot(execution.board(), execution.store()).measuring(execution.timer());
      if (!snapshot.check(expected).allowed()) {
        return;
      }
      final boolean coding = TicketWorkEligibility.needsWorkspace(expected);
      source = coding ? snapshot.source() : Optional.empty();
      if (coding && source.isEmpty()) {
        return;
      }
      TicketExecution.checkInterrupted();
      final Optional<TicketDbo> claimed = execution.owned(() -> begin(execution, expected));
      if (claimed.isEmpty()) {
        return;
      }
      ticket = claimed.orElseThrow();
      checkout = coding && ticket.type() != TicketType.TEST_FEATURE
          ? workspaces.open(execution, board, ticket, source.orElseThrow(),
              starting(execution, expected)) : Optional.empty();
    }
    if (ticket.ticketSubState().filter(STEPS.CODE_HEALTH::equals).isPresent()) {
      health.run(execution, ticket);
    } else if (ticket.type() == TicketType.TEST_FEATURE) {
      featureTest.run(execution, board, ticket, source.orElseThrow().commit());
    } else if (ticket.type() == TicketType.DREAMING) {
      dreaming.run(execution, ticket);
    } else if (ticket.type() == TicketType.YOLO) {
      yolo.run(execution, ticket);
    } else if (ticket.maintenance().isPresent()) {
      maintenance.run(execution, board, ticket);
    } else if (ticket.ticketSubState().filter(step -> step == STEPS.CANCELING).isPresent()) {
      cancellation.process(execution, board);
    } else if (ticket.ticketSubState().filter(step -> step == STEPS.PREPARING_RELEASE
        || step == STEPS.RELEASING || step == STEPS.ARCHIVING).isPresent()) {
      preparation.run(execution, board, ticket);
    } else if (ticket.ticketSubState().filter(step -> step == STEPS.MERGING
        || step == STEPS.REVERTING).isPresent()) {
      integration.run(execution, board);
    } else if (checkout.isPresent()) {
      if (ticket.ticketSubState().orElseThrow() == STEPS.DESIGNING) {
        design.run(execution, board, ticket, checkout.orElseThrow());
        return;
      }
      implementation.run(execution, board, checkout.orElseThrow());
      if (execution.ticket().ready() && execution.ticket().ticketSubState()
          .filter(step -> step == STEPS.MERGING).isPresent()) {
        integration.run(execution.preparation().next(execution), board);
      }
    }
  }

  private static boolean interruptedCorrection(TicketExecution execution) {
    final Optional<TicketPromptRequestDbo> pending =
        TicketStepHistory.latest(execution, execution.ticket())
            .filter(item -> item.request().correctionOf().isPresent() && item.response().isEmpty())
            .flatMap(item -> execution.store().prompts().find(execution.id(), item.request().id()));
    if (pending.isEmpty()) {
      return false;
    }
    final TicketPromptRequestDbo request = pending.get();
    final AttemptDiagnostics attempt = new AttemptDiagnostics(execution.id(), request.id(),
        execution.ticket().ticketSubState().orElseThrow(), Optional.empty(), Optional.empty());
    execution.record(TicketHarnessRunner.failed(request, "Correction interrupted before a reply "
        + "was saved. Review the original reply before retrying."),
        Optional.of(HarnessFailure.RUN.diagnostic(attempt)));
    return true;
  }

  private static boolean starting(TicketExecution execution, TicketMetadata expected) {
    return expected.status() == TicketStatus.TODO
        || expected.type() == TicketType.CODE_HEALTH && expected.responseVersion() == 0
        && expected.ready() && expected.version() == TicketStepHistory.transition(execution)
            .ticketVersion();
  }

  private static Optional<TicketDbo> begin(TicketExecution execution, TicketMetadata expected) {
    final TicketDbo ticket = execution.ticket();
    if (ticket.version() != expected.version()) {
      return Optional.empty();
    }
    if (ticket.status() == TicketStatus.TODO) {
      return Optional.of(execution.store().tickets().saveTicket(ticket.toBuilder()
          .status(TicketStatus.RUNNING)
          .ticketSubState(Optional.of(TicketWorkEligibility.initialStep(expected)))
          .ready(false).build()));
    }
    final Optional<TicketInputDbo> input = execution.store().input().current(ticket.id())
        .filter(TicketInputDbo::readyToResume);
    if (input.isPresent()) {
      execution.store().input().resume(ticket.id(), ticket.version(), input.orElseThrow().id());
    }
    final boolean integration = ticket.ticketSubState()
        .filter(step -> step == STEPS.MERGING || step == STEPS.REVERTING).isPresent();
    if (integration || (input.isEmpty() && ticket.ready())) {
      execution.store().timeLog().record(execution.ticket(), Phase.WORKING);
    }
    return Optional.of(execution.ticket());
  }
}

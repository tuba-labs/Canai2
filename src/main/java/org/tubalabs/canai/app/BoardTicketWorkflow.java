package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor
class BoardTicketWorkflow {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  private final BoardBaseStore boards;
  private final TicketStepAttempts attempts;
  private final TicketImplementation implementation;
  private final BoardTicketCancellation cancellation;
  private final TicketStageHooks hooks;

  void run(TicketExecution execution, TicketMetadata expected) throws IOException {
    checkInterrupted();
    final Optional<TicketDbo> claimed = execution.owned(() -> begin(execution, expected));
    if (claimed.isEmpty()) {
      return;
    }
    final TicketDbo ticket = claimed.orElseThrow();
    final Path board = boards.checkoutDirectory(execution.board());
    if (ticket.ticketSubState().filter(step -> step == STEPS.CANCELING).isPresent()) {
      cancellation.process(execution, board);
    } else if (ticket.ticketSubState().filter(step -> step == STEPS.IMPLEMENTING).isPresent()
        || (ticket.ticketSubState().filter(step -> step == STEPS.DESIGNING).isPresent()
            && design(execution, board, ticket))) {
      implementation.run(execution, board);
    }
  }

  private static Optional<TicketDbo> begin(TicketExecution execution, TicketMetadata expected) {
    final TicketDbo ticket = execution.ticket();
    if (ticket.version() != expected.version()) {
      return Optional.empty();
    }
    if (ticket.status() == TicketStatus.TODO) {
      return Optional.of(execution.store().tickets().saveTicket(ticket.toBuilder()
          .status(TicketStatus.RUNNING).ticketSubState(Optional.of(STEPS.DESIGNING))
          .ready(false).build()));
    }
    execution.store().input().current(ticket.id()).filter(TicketInputDbo::readyToResume)
        .ifPresent(round -> execution.store().input().resume(ticket.id(), ticket.version(),
            round.id()));
    return Optional.of(execution.ticket());
  }

  private boolean design(TicketExecution execution, Path board, TicketDbo ticket)
      throws IOException {
    final long entry = TicketStepAttempts.transition(execution).ticketVersion();
    final PromptWork work = PromptWork.builder().progress(attempts.progress(execution, ticket))
        .build();
    hooks.run(execution, TicketHook.BEGIN_DESIGN, entry, board, work);
    checkInterrupted();
    final Optional<Result> answered = attempts.obtain(execution, ticket, new Invocation(
        PromptType.DESIGN, work, ticket.suggestedDesignEngine(), board, Access.READ_ONLY));
    if (answered.isEmpty()) {
      return false;
    }
    final Result result = answered.orElseThrow();
    if (!(result.reply() instanceof PromptReply.Design design)) {
      TicketStepAttempts.park(execution, result);
      return false;
    }
    hooks.run(execution, TicketHook.END_DESIGN, entry, board, work);
    checkInterrupted();
    execution.owned(() -> execution.store().finishDesign(execution.ticket(),
        design.designDocument()));
    return true;
  }

  static void checkInterrupted() {
    if (Thread.currentThread().isInterrupted()) {
      throw new AgentException("Ticket execution interrupted.");
    }
  }
}

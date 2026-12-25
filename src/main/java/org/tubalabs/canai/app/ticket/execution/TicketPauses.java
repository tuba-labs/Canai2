package org.tubalabs.canai.app.ticket.execution;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.HarnessRun;

@Component
public final class TicketPauses {
  private final Map<Key, Turn> active = new ConcurrentHashMap<>();

  public record Control(UUID exchange, boolean stopping) {
  }

  private record Turn(Control control, HarnessRun run, Optional<TicketAgentTurn> managed) {
  }

  void register(Key key, TicketPromptRequestDbo request, HarnessRun run,
      Optional<TicketAgentTurn> managed) {
    // Leave single-use approvals, corrections and cleanup to their own recovery paths.
    if (request.correctionOf().isEmpty() && switch (request.type()) {
        case DESIGN, TEST_FEATURE, IMPLEMENTATION, IMPLEMENTATION_RESUME, MERGE, MERGE_RESUME,
            REVERT, REVERT_RESUME, DREAMING, CODE_HEALTH, YOLO_PLAN, MAINTENANCE_PLAN,
            MAINTENANCE_VERIFY -> true;
        default -> false;
      }) {
      final boolean stopping = managed.flatMap(TicketAgentTurn::pending)
          .filter(agent -> agent.stopping()).isPresent();
      if (stopping) {
        // A handover can happen between saving the intent and delivering the stop.
        run.cancel();
      }
      active.put(key, new Turn(new Control(request.id(), stopping), run, managed));
    }
  }

  public Map<TicketId, Control> controls(String board) {
    final Map<TicketId, Control> controls = new HashMap<>();
    active.forEach((key, turn) -> {
      if (key.boardId().equals(board)) {
        controls.put(key.ticketId(), turn.control());
      }
    });
    return Map.copyOf(controls);
  }

  public void request(String board, TicketId ticket, UUID exchange) {
    active.compute(new Key(board, ticket), (key, turn) -> {
      if (turn == null || !turn.control().exchange().equals(exchange)
          || turn.run().completion().toCompletableFuture().isDone()) {
        throw new TicketOptimisticLockingException("This run has already ended.");
      }
      if (turn.control().stopping()) {
        return turn;
      }
      turn.managed().ifPresent(agent -> agent.execution().store().leases()
          .stopping(agent.execution().lease(), exchange));
      turn.run().cancel();
      return new Turn(new Control(exchange, true), turn.run(), turn.managed());
    });
  }

  boolean finished(Key key, UUID exchange) {
    final AtomicBoolean stopping = new AtomicBoolean();
    active.computeIfPresent(key, (ignored, turn) -> {
      if (!turn.control().exchange().equals(exchange)) {
        return turn;
      }
      stopping.set(turn.control().stopping());
      return null;
    });
    return stopping.get();
  }
}

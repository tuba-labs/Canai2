package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;

/** Reconstruct the current request from the same ordered messages used for retry and reopen. */
public record RequirementsInterview(Kind mode, String instructions, boolean ready,
                                    Optional<TicketOrder> order) {
  static Optional<RequirementsInterview> active(List<Turn> turns) {
    final List<Turn> rounds = rounds(turns);
    if (rounds.isEmpty()) {
      return Optional.empty();
    }
    final Turn request = rounds.getFirst();
    final InterviewStep step = request.message().interview().orElseThrow();
    final Kind mode = step == InterviewStep.SINGLE ? Kind.SINGLE : Kind.BREAKDOWN;
    return Optional.of(new RequirementsInterview(mode, request.text(),
        rounds.getLast().readyToDraft(), request.message().order()));
  }

  public static List<Turn> rounds(List<Turn> turns) {
    for (int i = turns.size() - 1; i >= 0; i--) {
      final TurnDbo message = turns.get(i).message();
      if (message.kind() == Kind.COMPACT) {
        continue;
      }
      if (message.interview().isEmpty()) {
        break;
      }
      if (message.interview().orElseThrow().startsInterview()) {
        return turns.subList(i, turns.size()).stream()
            .filter(turn -> turn.message().interview().isPresent()).toList();
      }
    }
    return List.of();
  }

  public InvestigationMessage draft() {
    return new InvestigationMessage(mode, instructions, List.of(), Optional.empty(),
        Optional.empty(), Optional.empty(), order);
  }
}

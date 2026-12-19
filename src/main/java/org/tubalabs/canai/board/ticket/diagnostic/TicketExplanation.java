package org.tubalabs.canai.board.ticket.diagnostic;

import java.util.List;

/** Only shareable facts and guidance. No ticket text, exchanges or execution output. */
public record TicketExplanation(String workflow, String problem, String state, String next,
                                RecoveryActions actions, List<String> otherOptions,
                                List<String> evidence) {
  public String shareText() {
    final StringBuilder text = new StringBuilder("Canai · Needs input\n").append(workflow)
        .append("\n\n").append(problem).append("\n").append(state)
        .append("\n\n").append(next);
    otherOptions.forEach(option -> text.append("\n").append(option));
    if (!evidence.isEmpty()) {
      text.append("\n\nRecorded evidence\n").append(String.join("\n", evidence));
    }
    return text.toString();
  }
}

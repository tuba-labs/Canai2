package org.tubalabs.canai.board.ticket.subtask;

import java.util.List;
import java.util.stream.Collectors;

/** The same editable text travels through investigation review and promotion. */
public record SubtaskList(String instructions, String names) {
  public static final String HEADING = "## Ordered subtasks";
  public static final String QUESTION =
      "What should be done for each item, and how should I discover and order the subtasks?";

  public static String discovery(String answer) {
    return QUESTION + "\nUser reply: " + answer + "\nDiscover the ordered items now. "
        + "Call stage_ticket_drafts with exactly one SEQUENTIAL proposal. "
        + "Its text must contain shared instructions followed by a line reading "
        + HEADING + " and then one raw item per line in execution order, no bullets. "
        + "Do not register it.";
  }

  public static SubtaskList parse(String text) {
    // Recognize the heading even when either required section is absent.
    text = "\n" + text.replace("\r\n", "\n") + "\n";
    final int split = text.lastIndexOf("\n" + HEADING + "\n");
    if (split < 0) {
      throw new Invalid("Put the exact heading " + HEADING + " on its own line in text.");
    }
    return new SubtaskList(text.substring(0, split), text.substring(split + HEADING.length() + 2));
  }

  public SubtaskList {
    instructions = instructions.strip();
    names = names.lines().map(String::strip).filter(line -> !line.isEmpty())
        .collect(Collectors.joining("\n"));
    if (instructions.isEmpty()) {
      throw new Invalid("Enter shared instructions before " + HEADING + ".");
    }
    if (names.isEmpty()) {
      throw new Invalid("Enter at least one subtask after " + HEADING + ", one per line.");
    }
  }

  public static final class Invalid extends IllegalArgumentException {
    private Invalid(String message) {
      super(message);
    }
  }

  public String draft() {
    return instructions + "\n\n" + HEADING + "\n" + names;
  }

  public List<String> ordered() {
    return names.lines().toList();
  }
}

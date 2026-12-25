package org.tubalabs.canai.http.preparation;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;

public record PreparationView(String group, String summary, List<Reading> readings) {
  public record Reading(String label, String duration) {
  }

  public static PreparationView from(Preparation timing) {
    final List<Reading> readings = Arrays.stream(Phase.values())
        .filter(phase -> visible(phase, timing))
        .map(phase -> new Reading(label(phase), duration(timing, phase))).toList();
    final String summary = timing.milliseconds().containsKey(Phase.INVOCATION)
        ? duration(timing, Phase.INVOCATION) + " to harness" : "Harness invocation unavailable";
    return new PreparationView(group(timing), summary, readings);
  }

  static String group(Preparation timing) {
    final String operation = switch (timing.operation()) {
      case "IMPLEMENTING", "IMPLEMENTATION_RESUME" -> "Implementation";
      case "DESIGNING" -> "Design";
      case "MERGING", "MERGE_RESUME" -> "Merge";
      case "REVERTING", "REVERT_RESUME" -> "Revert";
      case "SINGLE" -> "Ticket suggestion";
      case "SEQUENTIAL" -> "Sequential ticket";
      case "BREAKDOWN" -> "Ticket breakdown";
      case "COMPACT" -> "Context compaction";
      default -> timing.operation().substring(0, 1)
          + timing.operation().substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
    };
    return operation + switch (timing.mode()) {
      case FRESH -> " · Fresh workspace";
      case RESUMED -> " · Resumed workspace";
      case NEW_CHAT -> " · New chat";
      case FOLLOW_UP -> " · Follow-up";
      case OTHER -> "";
    };
  }

  static boolean visible(Phase phase, Preparation timing) {
    return switch (phase) {
      case INVOCATION, STARTUP, MODEL_REQUEST -> true;
      default -> timing.milliseconds().containsKey(phase);
    };
  }

  private static String duration(Preparation timing, Phase phase) {
    final Long ms = timing.milliseconds().get(phase);
    return ms == null ? "Unavailable" : ms + " ms";
  }

  static String label(Phase phase) {
    return switch (phase) {
      case MESSAGE -> "Message setup";
      case SCHEDULING -> "Worker scheduling";
      case FETCH -> "Git fetch";
      case SYNC -> "Git synchronization";
      case WORKSPACE -> "Workspace";
      case CHECKOUT -> "Git checkout checks";
      case SETUP -> "Setup hook";
      case CLASSIFICATION -> "Classification check and run";
      case PROMPT -> "Prompt and context";
      case CAPACITY -> "Harness capacity wait";
      case FIRST_INVOCATION -> "To first AI invocation";
      case INVOCATION -> "Total to harness invocation";
      case LAUNCH -> "Harness launch";
      case STARTUP -> "Startup to model request";
      case MODEL_REQUEST -> "Total to first model request";
    };
  }
}

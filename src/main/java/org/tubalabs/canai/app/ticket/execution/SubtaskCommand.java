package org.tubalabs.canai.app.ticket.execution;

import java.util.Map;

public record SubtaskCommand(String action, long sequence, int item, String evidence) {
  public static SubtaskCommand parse(Map<?, ?> fields) {
    return new SubtaskCommand((String) fields.get("action"),
        ((Number) fields.get("sequence")).longValue(),
        Math.toIntExact(((Number) fields.get("item")).longValue()),
        (String) fields.get("evidence"));
  }
}

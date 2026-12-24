package org.tubalabs.canai.app.ticket.execution;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;

public record SubtaskCommand(String action, long sequence, int item, String evidence,
                             @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> files,
                             @JsonInclude(JsonInclude.Include.NON_EMPTY) List<SubtaskImage> images) {
  public SubtaskCommand {
    files = files == null ? List.of() : List.copyOf(files);
    images = SubtaskImage.validated(images);
    if (!files.isEmpty() && !action.equals("images")
        || !images.isEmpty()
        && !Set.of("complete", "correct", "no_change", "fail").contains(action)) {
      throw new IllegalArgumentException("Unexpected screenshot fields.");
    }
  }

  public SubtaskCommand(String action, long sequence, int item, String evidence) {
    this(action, sequence, item, evidence, List.of(), List.of());
  }

  public static SubtaskCommand parse(Map<?, ?> fields) {
    final List<?> files = fields.containsKey("files") ? (List<?>) fields.get("files") : List.of();
    final List<?> images = fields.containsKey("images")
        ? (List<?>) fields.get("images") : List.of();
    return new SubtaskCommand((String) fields.get("action"),
        ((Number) fields.get("sequence")).longValue(),
        Math.toIntExact(((Number) fields.get("item")).longValue()),
        (String) fields.get("evidence"), files.stream().map(String.class::cast).toList(),
        images.stream().map(SubtaskCommand::image).toList());
  }

  private static SubtaskImage image(Object entry) {
    if (!(entry instanceof Map<?, ?> fields)
        || !fields.keySet().equals(Set.of("name", "fileId", "alt"))) {
      throw new IllegalArgumentException("Expected a screenshot reference.");
    }
    return new SubtaskImage((String) fields.get("name"),
        TicketFields.uuid((String) fields.get("fileId")), (String) fields.get("alt"));
  }
}

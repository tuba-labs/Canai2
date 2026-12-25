package org.tubalabs.canai.app.dream;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;

public record DreamGroup(String name, List<DreamReviewDbo> items) {
  public Optional<DreamReviewDbo> proposal() {
    return items.stream().filter(DreamReviewDbo::proposal).findFirst();
  }

  public List<DreamReviewDbo> approvable() {
    if (proposal().isPresent()) {
      return List.of();
    }
    return items.stream().filter(DreamReviewDbo::editable)
        .filter(row -> row.finding().kind() != Kind.INSTRUCTIONS).toList();
  }

  public List<DreamReviewDbo> rejectable() {
    return items.stream().filter(item -> item.state() == State.PENDING).toList();
  }

  public Map<Kind, List<DreamReviewDbo>> preview() {
    return items.stream().filter(DreamReviewDbo::editable)
        .collect(Collectors.groupingBy(row -> row.finding().kind()));
  }

  public boolean multipleInstructions() {
    return items.stream().filter(item -> item.finding().kind() == Kind.INSTRUCTIONS)
        .count() > 1;
  }

  public String revision() {
    final String ids = items.stream().map(row -> row.id() + "/" + row.finding()).sorted()
        .collect(Collectors.joining(","));
    return UUID.nameUUIDFromBytes((name + "\n" + ids).getBytes(StandardCharsets.UTF_8)).toString();
  }
}

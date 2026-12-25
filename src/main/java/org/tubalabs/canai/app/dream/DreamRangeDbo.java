package org.tubalabs.canai.app.dream;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;

record DreamRangeDbo(boolean scheduled, boolean all, boolean unassigned, Optional<LocalDate> date,
                     Map<String, Category> revisions) {
  record Category(String reference, Optional<String> instructions) {
  }

  boolean includes(UUID id, KnowledgeSnapshot snapshot) {
    return snapshot.products().containsKey(id)
        ? snapshot.products().get(id).category().stream().anyMatch(revisions::containsKey)
        : snapshot.lessons().containsKey(id)
            && snapshot.lessons().get(id).categories().stream().anyMatch(revisions::containsKey);
  }

  boolean permits(DreamFinding item, KnowledgeSnapshot snapshot) {
    return all || (item.category().isEmpty() || revisions.containsKey(item.category()))
        && (item.action() != Action.MERGE || revisions.containsKey(item.content()))
        && item.target().stream().allMatch(id -> includes(id, snapshot))
        && item.keep().stream().allMatch(id -> includes(id, snapshot));
  }

  String description() {
    return date.map(value -> "Since " + value).orElse("")
        + (all ? " / All categories" : " / Only categories: "
            + String.join(", ", revisions.keySet().stream().sorted().toList()));
  }
}

package org.tubalabs.canai.board.knowledge.audit;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Role;

/** Only approved products and visible Lessons can be reviewed. */
public record AuditEntry(UUID id, Role kind, String category, String summary, String body,
                         String revision, boolean forceFact) {
  public static Map<UUID, AuditEntry> entries(KnowledgeSnapshot snapshot) {
    final Map<UUID, AuditEntry> entries = new HashMap<>();
    snapshot.products().forEach((id, product) -> entries.put(id,
        new AuditEntry(id, Role.PRODUCT, product.category().getFirst(),
            product.memorySummary(), product.memory(), product.revision(), product.forceFact())));
    snapshot.lessons().forEach((id, lesson) -> {
      if (entries.put(id, new AuditEntry(id, Role.LESSON, lesson.categories().getFirst(),
          lesson.summary(), lesson.content(), lesson.revision().toString(), false)) != null) {
        throw new IllegalArgumentException("A product and a Lesson share the same ID.");
      }
    });
    return Map.copyOf(entries);
  }

  public int characters() {
    return body.codePointCount(0, body.length());
  }

  public boolean product() {
    return kind == Role.PRODUCT;
  }
}

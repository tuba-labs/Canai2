package org.tubalabs.canai.app.knowledge.audit;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Verdict;

public record AuditReport(AuditRunDbo run, List<AuditReviewDbo> rows,
                          Map<UUID, AuditEntry> originals, Map<UUID, AuditEntry> current) {
  static AuditReport load(AuditStore store, AuditRunDbo run, Map<UUID, AuditEntry> originals,
      Map<UUID, AuditEntry> current) throws IOException {
    final List<AuditReviewDbo> rows = new ArrayList<>();
    for (final UUID entry : originals.keySet()) {
      rows.add(store.read(run.id(), entry));
    }
    rows.sort(Comparator.comparing((AuditReviewDbo row) -> row.finding().verdict())
        .thenComparing(row -> originals.get(row.finding().entry()).summary())
        .thenComparing(row -> row.finding().entry()));
    return new AuditReport(run, List.copyOf(rows), originals, current);
  }

  public boolean changed(UUID id) {
    return !originals.get(id).equals(current.get(id));
  }

  public long count(Action action) {
    return rows.stream().filter(row -> action == row.finding().action()).count();
  }

  public long originalCharacters() {
    return originals.values().stream().mapToLong(AuditEntry::characters).sum();
  }

  public long currentCharacters() {
    return current.values().stream().mapToLong(AuditEntry::characters).sum();
  }

  public String status(AuditReviewDbo item) {
    if (item.decision().isEmpty()) {
      return changed(item.finding().entry()) ? "Changed" : "To review";
    }
    return switch (item.decision().get()) {
      case KEEP -> "Kept";
      case REWRITE -> "Rewritten";
      case MERGE -> "Merged";
      case DELETE -> "Deleted";
    };
  }

  public long facts() {
    return originals.values().stream().filter(AuditEntry::product)
        .filter(entry -> entry.forceFact() || entry.characters() <= run.factLimit()).count();
  }

  public long products() {
    return originals.values().stream().filter(AuditEntry::product).count();
  }

  public long conflicts() {
    return rows.stream().filter(row -> row.finding().verdict() == Verdict.CONFLICT).count();
  }

  public long pending() {
    return rows.stream().filter(row -> row.decision().isEmpty() && !changed(row.finding().entry()))
        .count();
  }

  public String format(AuditEntry item, String text) {
    final int length = text.codePointCount(0, text.length());
    final String kind = !item.product() ? "Advisory Lesson"
        : item.forceFact() || length <= run.factLimit() ? "Fact" : "Reference";
    return kind + " · " + length + " characters";
  }
}

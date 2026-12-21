package org.tubalabs.canai.app.dream;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;

record DreamScope(UUID id, Instant at, Path source, Path board, String fromTesting,
                  String testing, String base, String history, String after, List<String> archives,
                  KnowledgeVersion catalog, List<DreamCheckDbo> checks) {

  List<String> tickets() {
    return archives.stream().map(path -> path.substring(path.lastIndexOf('/') + 1)).toList();
  }

  String description() {
    return "Testing " + (fromTesting.isEmpty() ? "baseline" : fromTesting) + " → " + testing
        + "\nBoard " + (base.isEmpty() ? "baseline" : base) + " → " + history
        + "\nCompleted tickets in scope\n" + String.join("\n", archives);
  }

  String prompt() {
    final StringBuilder context = new StringBuilder(description());
    context.append("\nBoard checkout for read-only git show <board revision>:<path>\n")
        .append(board).append("\nKnowledge revision ").append(catalog.revision())
        .append("\nDue for verification\n");
    checks.forEach(check -> context.append(check.entry()).append(" ")
        .append(check.summary()).append('\n'));
    return context.toString();
  }
}

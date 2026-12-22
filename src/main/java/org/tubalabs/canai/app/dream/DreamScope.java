package org.tubalabs.canai.app.dream;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;

record DreamScope(UUID id, Instant at, Path source, Path board, String fromTesting,
                  String testing, String base, String history, String after, List<String> archives,
                  KnowledgeVersion catalog, List<DreamCheckDbo> checks,
                  Optional<DeepDreamDbo> discovery) {

  static DreamScope discover(UUID id, Instant at, Path source, Path board, String testing,
      KnowledgeVersion catalog, DeepDreamDbo selection) {
    return new DreamScope(id, at, source, board, "", testing, "", "", "", List.of(), catalog,
        List.of(), Optional.of(selection));
  }

  List<String> tickets() {
    return archives.stream().map(path -> path.substring(path.lastIndexOf('/') + 1)).toList();
  }

  String description() {
    if (discovery.isPresent()) {
      return discovery.orElseThrow().description() + "\nTesting revision " + testing;
    }
    return "Testing " + (fromTesting.isEmpty() ? "baseline" : fromTesting) + " → " + testing
        + "\nBoard " + (base.isEmpty() ? "baseline" : base) + " → " + history
        + "\nCompleted tickets in scope\n" + String.join("\n", archives);
  }

  String prompt() {
    if (discovery.isPresent()) {
      return description() + "\n" + discovery.orElseThrow().prompt()
          + "\nKnowledge revision " + catalog.revision() + "\nExisting categories (data)\n"
          + String.join("\n", catalog.categories());
    }
    final StringBuilder context = new StringBuilder(description());
    context.append("\nBoard checkout for read-only git show <board revision>:<path>\n")
        .append(board).append("\nKnowledge revision ").append(catalog.revision())
        .append("""


            In generality rate every checked Product knowledge and Lesson ID independently.
            Ignore usage and popularity. How easily could a competent AI infer the information
            from general knowledge, repository instructions, source and tests? Use 1 for obvious,
            2 for easy to find, 3 for moderate inference, 4 for hard to find and 5 for specialized
            rules, exceptions or rationale that would be very difficult to infer.
            Due for verification
            """);
    checks.forEach(check -> context.append(check.entry()).append(" ")
        .append(check.summary()).append('\n'));
    return context.toString();
  }
}

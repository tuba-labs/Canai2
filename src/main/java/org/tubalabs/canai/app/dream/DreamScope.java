package org.tubalabs.canai.app.dream;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.integration.git.DreamFile;

@Builder(toBuilder = true)
record DreamScope(UUID id, Instant at, Path source, Path board, String fromTesting,
                  String testing, String base, String history, String after, List<String> archives,
                  KnowledgeVersion catalog, List<DreamCheckDbo> checks,
                  Optional<DeepDreamDbo> discovery, List<DreamFile> files,
                  Optional<DreamTaskDbo> task) {

  static DreamScope discover(UUID id, Instant at, Path source, Path board, String testing,
      KnowledgeVersion catalog, DeepDreamDbo selection) {
    return new DreamScope(id, at, source, board, "", testing, "", "", "", List.of(), catalog,
        List.of(), Optional.of(selection), List.of(), Optional.empty());
  }

  // Legacy maintenance plans predate assignment-specific permissions.
  List<DreamFinding> allowed(List<DreamFinding> findings) {
    if (task.isPresent()) {
      final DreamAssignment assignment = task.get().assignment();
      if (!findings.stream().allMatch(item -> assignment.permits(item)
          && task.get().range().map(range -> range.permits(item, catalog.snapshot()))
              .orElse(true))) {
        throw new IllegalArgumentException("Finding outside the assigned review.");
      }
      return findings;
    }
    return findings.stream().filter(item -> discovery
        .map(selection -> selection.includes(item.kind()) && item.action() == Action.CREATE)
        .orElse(item.kind() != Kind.PRODUCT || item.action() != Action.CREATE)).toList();
  }

  List<String> tickets() {
    return archives.stream().map(path -> path.substring(path.lastIndexOf('/') + 1)).toList();
  }

  String description() {
    if (discovery.isPresent()) {
      return discovery.orElseThrow().description() + "\nTesting revision " + testing;
    }
    return task.map(value -> value.assignment().label + " / "
        + (value.full() ? "Full review" : value.range().flatMap(DreamRangeDbo::date).isPresent()
            ? "" : "Changes only")
        + value.range().map(DreamRangeDbo::description).orElse("") + "\n"
        + "Subject: " + files.stream().map(DreamFile::path).findFirst()
            .or(() -> checks.stream().map(DreamCheckDbo::summary).findFirst())
            .or(() -> tickets().stream().findFirst()).orElse("Category catalog")
        + " (" + files.size() + " files, " + checks.size() + " entries, "
        + archives.size() + " tickets)\n"
        + (value.full() || value.range().isPresent() ? ""
            : "Files: " + String.join(", ", files.stream()
            .map(DreamFile::path).toList()) + "\nEntries: " + String.join(", ", checks.stream()
            .map(DreamCheckDbo::summary).toList()) + "\n")).orElse("")
        + "Testing " + (fromTesting.isEmpty() ? "baseline" : fromTesting) + " → " + testing
        + "\nBoard " + (base.isEmpty() ? "baseline" : base) + " → " + history
        + "\nCompleted tickets in scope\n" + String.join("\n", archives);
  }

  String prompt() {
    final StringBuilder manifest = new StringBuilder("""
        Read every numbered file in this batch. These are pinned testing blobs. Use the original
        paths below in citations and return all examined paths in files, even with no findings.
        Omit any unfinished path. Use [] when this list is empty. Do not inspect agent instructions.
        """);
    int index = 0;
    for (final DreamFile file : files) {
      manifest.append(++index).append(".txt = ").append(file.path()).append('\n');
    }
    if (discovery.isPresent()) {
      return """
          First read overview.txt for a cross-project sample of pinned evidence. Use it to
          understand the product. Only numbered batch files count for coverage and citations.
          """ + manifest + description() + "\n" + discovery.orElseThrow().prompt()
          + "\nKnowledge revision " + catalog.revision() + "\nExisting categories (data)\n"
          + String.join("\n", catalog.categories());
    }
    task.flatMap(DreamTaskDbo::range).filter(range -> !range.all()).ifPresent(range ->
        manifest.append("Review shared evidence ONLY for the selected categories. Keep every "
            + "finding, target, survivor and merge within them. Other categories are context "
            + "only. Do not create categories.\n"));
    final StringBuilder context = manifest
        .append(task.map(value -> value.assignment().instructions).orElse(""))
        .append("For catalog evidence cite a checked entry UUID or exact category name.\n")
        .append(description());
    context.append("\nExisting categories\n").append(String.join("\n", catalog.categories()))
        .append("\nKnowledge revision ").append(catalog.revision())
        .append("""


            When checking entries or tickets, reference/index.tsv maps original paths to pinned
            files for targeted lookups only. Do not repeat discovery on reference material.
            In generality rate every checked Product knowledge and Lesson ID independently.
            Ignore usage and popularity. How easily could a competent AI infer the information
            from general knowledge, source and tests? Use 1 for obvious,
            2 for easy to find, 3 for moderate inference, 4 for hard to find and 5 for specialized
            rules, exceptions or rationale that would be very difficult to infer.
            Due for verification
            """);
    checks.forEach(check -> context.append(check.entry()).append(" ")
        .append(check.summary()).append('\n'));
    return context.toString();
  }
}

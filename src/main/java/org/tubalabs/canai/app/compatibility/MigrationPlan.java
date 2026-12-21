package org.tubalabs.canai.app.compatibility;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.compatibility.Assessment.Kind;
import org.tubalabs.canai.app.compatibility.Assessment.Section;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.board.memories.MemoryDbo;

public record MigrationPlan(Result review, Map<String, String> changes,
                            Map<UUID, MemoryDbo> approved) {
  private static final String AUTHORITY = """
      ## Product requirements

      Maintain product requirements in CanAI Knowledge instead of separate design documents.
      Propose changes there for human approval. Approved Product knowledge is authoritative.
      This supersedes any directions here or elsewhere to maintain product rules in design
      documents. Keep technical instructions in the repository. Use existing design documents
      for technical guidance and background. Surface discrepancies for human review.
      """;

  public static MigrationPlan preview(Result review, Set<Integer> selected) {
    final Map<String, String> files = review.source().files();
    final Map<String, String> edits = new LinkedHashMap<>();
    final Map<UUID, MemoryDbo> approved = new LinkedHashMap<>();
    final List<Section> sections = review.assessment().sections();
    for (final int index : selected.stream().sorted().toList()) {
      if (index < 0 || index >= sections.size() || !sections.get(index).selectable()) {
        throw new IllegalArgumentException("Review the selected sections again.");
      }
      final Section section = sections.get(index);
      final MemoryDbo entry = replacement(review, section, approved);
      approved.put(entry.entryId(), entry);
      DocumentChanges.move(files, edits, section, entry.entryId());
    }
    DocumentChanges.repair(files, edits);
    final String agents = edits.getOrDefault("AGENTS.md", files.getOrDefault("AGENTS.md", ""));
    final String after = agents.contains(AUTHORITY) ? agents
        : agents + (agents.isEmpty() ? "" : "\n\n") + AUTHORITY;
    if (!after.equals(files.get("AGENTS.md"))) {
      edits.put("AGENTS.md", after);
    }
    if (edits.isEmpty()) {
      throw new IllegalArgumentException("No changes selected.");
    }
    return new MigrationPlan(review, Map.copyOf(edits), Map.copyOf(approved));
  }

  private static MemoryDbo replacement(Result review, Section part, Map<UUID, MemoryDbo> draft) {
    final Map<UUID, MemoryDbo> entries = review.inputs().entries();
    final MemoryDbo existing = part.existing(entries);
    if (existing != null) {
      final MemoryDbo current = draft.getOrDefault(existing.entryId(), existing);
      if (part.kind() == Kind.EQUIVALENT || current.memory().contains(part.excerpt())) {
        return current;
      }
      return current.toBuilder().memory(current.memory() + "\n\n" + part.excerpt())
          .memorySummary("").build();
    }
    for (final Map<UUID, MemoryDbo> catalog : List.of(entries, draft)) {
      for (final MemoryDbo entry : catalog.values()) {
        if (entry.memory().strip().equals(part.excerpt().strip())) {
          return draft.getOrDefault(entry.entryId(), entry);
        }
      }
    }
    final UUID id = UUID.randomUUID();
    return MemoryDbo.draft(id + ".md", List.of(part.category()), part.excerpt())
        .toBuilder().entryId(id).title(part.title()).build();
  }
}

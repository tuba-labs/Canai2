package org.tubalabs.canai.app.dream;

import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.settings.DreamJobsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;

@RequiredArgsConstructor
public enum DreamAssignment {
  DISCOVER("Discover", """
      CREATE missing PRODUCT, LESSON and CATEGORY findings only. Identify the subject of
      each change and look for missing rules specific to that subject. Use existing category
      names or propose a distinct category with its purpose in content.
      """),
  CLEAN_UP("Clean up", """
      Check Product knowledge and Lessons for obsolete or redundant information. Prefer
      UPDATE if useful information remains. REMOVE only obsolete entries or CONSOLIDATE
      duplicates. Require evidence of an intentional requirements change to revise or
      remove Product intent. Report suspected bugs as REGRESSION against the approved
      Product entry for human investigation. Never rewrite intent to match a possible bug.
      """),
  ORGANIZE("Organize", """
      Compare category meanings. MERGE only equivalent categories, never related but
      distinct subjects. Use kind CATEGORY, category for the survivor and content for
      the exact retiring name. Omit target. For missing alternate names CREATE INSTRUCTIONS
      with the full preserved instructions and an Also known as line. CONSOLIDATE duplicate
      entries and UPDATE misfiled entries with their correct category.
      """);

  final String label;
  final String instructions;

  public String label() {
    return label;
  }

  public boolean enabled(DreamJobsDbo jobs) {
    return switch (this) {
      case DISCOVER -> jobs.discover();
      case CLEAN_UP -> jobs.cleanUp();
      case ORGANIZE -> jobs.organize();
    };
  }

  boolean permits(DreamFinding item) {
    final Action action = item.action();
    return switch (this) {
      case DISCOVER -> action == Action.CREATE && item.kind() != Kind.INSTRUCTIONS;
      case CLEAN_UP -> action != Action.CREATE && action != Action.MERGE;
      case ORGANIZE -> action == Action.MERGE || action == Action.UPDATE
          || action == Action.CONSOLIDATE
          || action == Action.CREATE && item.kind() == Kind.INSTRUCTIONS;
    };
  }
}

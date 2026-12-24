package org.tubalabs.canai.app.dream;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

/** A one-time, additive review independent of the maintenance window. */
public record DeepDreamDbo(boolean categories, boolean product, boolean instructions,
                           boolean lessons) {
  public static DeepDreamDbo selected(Set<Kind> kinds, boolean emptyCatalog) {
    if (kinds.isEmpty() || kinds.equals(Set.of(Kind.PRODUCT))) {
      throw new InvalidSelection("Select Categories, Category instructions or Lessons.");
    }
    if (emptyCatalog && !kinds.contains(Kind.CATEGORY)) {
      throw new InvalidSelection("Select Categories to organize the first findings.");
    }
    return new DeepDreamDbo(kinds.contains(Kind.CATEGORY), false,
        kinds.contains(Kind.INSTRUCTIONS), kinds.contains(Kind.LESSON));
  }

  public static final class InvalidSelection extends IllegalArgumentException {
    private InvalidSelection(String message) {
      super(message);
    }
  }

  boolean includes(Kind kind) {
    return switch (kind) {
      case CATEGORY -> categories;
      case PRODUCT -> false;
      case INSTRUCTIONS -> instructions;
      case LESSON -> lessons;
    };
  }

  String description() {
    return Arrays.stream(Kind.values()).filter(this::includes).map(Kind::name)
        .collect(Collectors.joining(", ", "Deep Dream · ", ""));
  }

  String prompt() {
    return """
        Discover only the selected kinds above. Examine the project even with no tickets or
        knowledge. The supplied batch includes eligible source, documentation and tests.
        Discover categories and their dependent findings together now. Never wait for approval.
        Give each finding a short one-line summary, a category and complete content.
        Report what you inspected. Leave checked and tickets empty. CREATE only. Cite exact
        repository-relative paths with concrete supporting evidence and line references.
        Use board tools to avoid duplicates. Respect approved intent.
        CATEGORY names a functional area in category. Explain its purpose in content.
        INSTRUCTIONS gives AI guidance specific to that category.
        Never propose Product knowledge.
        For LESSON, apply the Knowledge findings criteria below even on an empty board.
        Use exact existing categories or ones proposed in this or earlier batches of this run.
        Propose only new categories and at most one instruction document per category.
        All proposals await human review. Do not suggest replacements or removals.
        """;
  }

  void validate(KnowledgeVersion catalog, List<DreamFinding> findings) {
    final Set<String> available = findings.stream().filter(item -> item.kind() == Kind.CATEGORY)
        .map(DreamFinding::category).collect(Collectors.toSet());
    for (final DreamFinding finding : findings) {
      final String name = finding.category();
      if (!includes(finding.kind()) || finding.action() != Action.CREATE
          || !catalog.categories().contains(name) && !available.contains(name)
          || !catalog.aliases().canonical(name).equals(name)
          || !MemoryCategoryName.normalize(name).equals(name)) {
        throw new IllegalArgumentException("Finding outside the selected discovery scope.");
      }
    }
  }
}

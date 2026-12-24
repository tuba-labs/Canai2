package org.tubalabs.canai.board.skills;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitSkills;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Snapshot;

public final class SkillCatalog {
  private final Snapshot snapshot;
  private final List<Entry> entries = new ArrayList<>();
  private final List<String> unavailable;

  public SkillCatalog(Snapshot snapshot) {
    this.snapshot = snapshot;
    unavailable = new ArrayList<>(snapshot.unreadable());
    snapshot.documents().forEach((directory, source) -> {
      try {
        entries.add(new Entry(directory, SkillDocument.parse(source).skill()));
      } catch (final InvalidSkill e) {
        unavailable.add(directory);
      }
    });
    entries.sort(Comparator.comparing(entry -> entry.skill().name()));
  }

  public String revision() {
    return snapshot.revision();
  }

  public List<Entry> entries() {
    return List.copyOf(entries);
  }

  public List<String> unavailable() {
    return List.copyOf(unavailable);
  }

  public Entry find(String directory) {
    return entries.stream().filter(entry -> entry.directory().equals(directory)).findFirst()
        .orElseThrow(() -> new InvalidSkill("Choose an existing repository skill from the list."));
  }

  public Change review(Optional<String> existing, SkillDbo draft) {
    validate(draft);
    final String directory = existing.map(this::find).map(Entry::directory).orElse(draft.name());
    if (existing.isEmpty() && snapshot.occupied().stream().anyMatch(directory::equalsIgnoreCase)) {
      throw new InvalidSkill("skillName", "That directory already exists. Choose a different name.");
    }
    if (entries.stream().anyMatch(entry -> !entry.directory().equals(directory)
        && entry.skill().name().equalsIgnoreCase(draft.name()))) {
      throw new InvalidSkill("skillName", "A skill with that name already exists.");
    }
    final String before = snapshot.documents().getOrDefault(directory, "");
    final String after = existing.isPresent() ? SkillDocument.parse(before).edit(draft)
        : SkillDocument.create(draft);
    if (before.equals(after)) {
      throw new InvalidSkill("Edit the skill before reviewing changes.");
    }
    if (!SkillDocument.parse(after).skill().equals(draft)) {
      throw new InvalidSkill("Check the name and description. The YAML could not be preserved.");
    }
    return new Change(revision(), directory, before, after);
  }

  private void validate(SkillDbo draft) {
    final String name = draft.name();
    if (name.length() > 64 || !name.matches("[a-z0-9]+(-[a-z0-9]+)*")
        || !GitSkills.validDirectory(name)) {
      throw new InvalidSkill("skillName",
          "Use up to 64 lowercase letters or digits with single hyphens "
          + "between words. Avoid reserved device names.");
    }
    if (draft.description().isBlank() || draft.description().length() > 1024) {
      throw new InvalidSkill("description",
          "Describe when to use the skill in up to 1,024 characters.");
    }
    if (draft.instructions().isBlank() || draft.instructions().contains("\0")) {
      throw new InvalidSkill("instructions", "Enter the instructions as Markdown text.");
    }
  }

  public record Entry(String directory, SkillDbo skill) {
  }
}

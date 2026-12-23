package org.tubalabs.canai.board.skills;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.integration.git.GitSkills.Change;
import org.tubalabs.canai.integration.git.GitSkills.Snapshot;

class SkillCatalogTest {
  private final SkillDbo draft = new SkillDbo("check-ui", "Review: \"UI\" #1\nCheck widths",
      "\n# Review\n\nSee [steps](references/steps.md).\n");

  @Test
  void opensRepositorySkillByDirectoryAndRenamesInPlace() throws IOException {
    final String text = Files.readString(Path.of(".agents/skills/ui-design/SKILL.md"));
    final SkillCatalog catalog = catalog(text);
    final SkillDbo original = catalog.find("ui-design").skill();
    assertThat(original.name()).isEqualTo("ui-design");
    assertThat(original.instructions()).contains("JetBrains");
    final SkillDbo renamed = original.toBuilder().name("ui-review").build();
    final Change change = catalog.review(Optional.of("ui-design"), renamed);
    assertThat(change.path()).isEqualTo(".agents/skills/ui-design/SKILL.md");
    assertThat(change.after()).isEqualTo(text.replace("name: ui-design", "name: \"ui-review\""));
    assertThat(catalog(change.after()).find("ui-design").skill()).isEqualTo(renamed);
  }

  @Test
  void preservesUnrelatedYamlCommentsUnicodeAndLineEndings() {
    final String text = """
        ---
        metadata:
          title: 🧰
        description: >-
          This is a long
          description.
        name: 'old' # retained
        allowed-tools: [Read, Edit]
        ---
        Original
        """.replace("\n", "\r\n");
    final Change change = catalog(text).review(Optional.of("ui-design"), draft);
    assertThat(change.after()).startsWith("---\r\nmetadata:\r\n  title: 🧰\r\n")
        .contains("name: \"check-ui\" # retained\r\nallowed-tools: [Read, Edit]\r\n")
        .endsWith(draft.instructions().replace("\n", "\r\n"));
    assertThat(catalog(change.after()).find("ui-design").skill()).isEqualTo(draft);
  }

  @Test
  void createsWithSafeYamlAndRejectsDuplicateNamesAndOccupiedDirectories() {
    final SkillCatalog catalog = catalog("broken");
    assertThat(catalog.unavailable()).containsExactly("ui-design");
    final Change created = catalog.review(Optional.empty(), draft);
    assertThat(created.path()).isEqualTo(".agents/skills/check-ui/SKILL.md");
    final SkillCatalog existing = catalog(created.after());
    assertThat(existing.find("ui-design").skill()).isEqualTo(draft);
    assertThatThrownBy(() -> existing.review(Optional.empty(), draft))
        .isInstanceOf(InvalidSkill.class).hasMessageContaining("already exists");
    assertThatThrownBy(() -> catalog.review(Optional.empty(),
        draft.toBuilder().name("ui-design").build())).hasMessageContaining("directory");
    assertThatThrownBy(() -> existing.review(Optional.of("ui-design"), draft))
        .hasMessageContaining("Edit the skill");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "Bad", "-start", "end-", "two--words", "with space", "foo:bar",
      "../elsewhere", "..\\system", "a/b", "nul", "con", "a_b", ".git", "a.b",
      "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"})
  void rejectsUnsafeNamesAndUndiscoveredEditTargets(String name) {
    final SkillCatalog catalog = catalog(SkillDocument.create(draft));
    assertThatThrownBy(() -> catalog.review(Optional.empty(), draft.toBuilder().name(name).build()))
        .isInstanceOf(InvalidSkill.class).hasMessageContaining("lowercase");
    assertThatThrownBy(() -> catalog.review(Optional.of(name), draft))
        .isInstanceOf(InvalidSkill.class).hasMessageContaining("existing repository skill");
  }

  @Test
  void rejectsEmptyContentAndAmbiguousHeaders() {
    final SkillCatalog catalog = catalog("---\nname: a\nname: b\ndescription: test\n---\nok");
    assertThat(catalog.entries()).isEmpty();
    assertThatThrownBy(() -> catalog.review(Optional.empty(),
        draft.toBuilder().description(" ").build())).hasMessageContaining("Describe");
    assertThatThrownBy(() -> catalog.review(Optional.empty(),
        draft.toBuilder().instructions("\n").build())).hasMessageContaining("Markdown");
  }

  private SkillCatalog catalog(String text) {
    return new SkillCatalog(new Snapshot("a".repeat(40), Set.of("ui-design"),
        Map.of("ui-design", text), List.of()));
  }
}

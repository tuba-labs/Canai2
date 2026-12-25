package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

class GroupedKnowledgePromptTest extends BoardPromptFixture {
  @Test
  void rendersEachCategoryOnceWithOnlyItsSelectedEntries() throws IOException {
    final TicketId id = create().id();
    final PromptInput.Saved input = new PromptInput.Saved(id);
    final LessonService lessons = new LessonService(checkout, memories);
    for (final String name : List.of("Board", "Empty", "Help", "UI", "Other")) {
      memories.createCategory(name);
      if (!name.equals("Other")) {
        store.categories().add(id, name, "Editor");
      }
      if (!name.equals("Empty")) {
        memories.saveCategoryInstructions(name, "Guide for " + name, "");
      }
    }
    final MemoryDbo fact = memories.createProduct("Board", List.of("Board"), "Board fact.");
    final MemoryDbo reference = memories.createProduct("Board manual", List.of("BOARD"),
        "x".repeat(200));
    final LessonDbo lesson = lessons.create("Board advice", "Private details", List.of("Board"),
        Optional.empty());
    final MemoryDbo ui = memories.createProduct("UI", List.of("UI"), "UI fact.");
    final LessonDbo tip = lessons.create("UI advice", "Private details", List.of("UI"),
        Optional.empty());
    final MemoryDbo direct = memories.createProduct("Link", List.of("Other"), "Linked only.");
    memories.createProduct("Unrelated", List.of("Other"), "Hidden fact.");
    lessons.create("Hidden advice", "Private details", List.of("Other"), Optional.empty());
    store.memories().connect(id, fact.memoryId(), "Editor");
    store.memories().connect(id, direct.entryId().toString(), "Editor");
    final List<UUID> selected = List.of(fact.entryId(), reference.entryId(), lesson.entryId(),
        ui.entryId(), tip.entryId(), direct.entryId());
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME, PromptType.TEST_FEATURE)) {
      final RenderedPrompt result = prompts.render(type, input);
      assertThat(result.text()).containsSubsequence("Order implies no priority",
          "take precedence over category instructions", "### Board", "Guide for Board",
          "#### Approved Product facts", "Board fact.", "#### Product references", "Board manual",
          "#### Advisory Lesson references", "Board advice", "### Help", "Guide for Help",
          "### Other", "Linked only.", "### UI", "Guide for UI", "UI fact.", "UI advice")
          .containsOnlyOnce("Guide for Board").containsOnlyOnce("Guide for UI")
          .containsOnlyOnce("Guide for Help").containsOnlyOnce("### Board")
          .containsOnlyOnce("#### Product references")
          .doesNotContain("## Category instructions", "### Empty", "Guide for Other",
              "Hidden fact.", "Hidden advice", "Private details", "x".repeat(200),
              "\nproductKnowledge:", "\nlessons:", "references: []", "facts: []");
      assertThat(result.suppliedKnowledge().orElseThrow())
          .containsExactlyInAnyOrderElementsOf(selected);
      selected.forEach(key -> assertThat(result.text()).containsOnlyOnce(key.toString()));
      final KnowledgeVersion pinned = KnowledgeVersion.read(checkout,
          result.contextRevision().orElseThrow());
      assertThat(pinned.snapshot().lessons().get(lesson.entryId()).content())
          .isEqualTo("Private details");
      assertThat(pinned.snapshot().products().get(reference.entryId()).memory())
          .isEqualTo(reference.memory());
    }
    assertThat(prompts.render(PromptType.MERGE, input).text())
        .containsSubsequence("### Board", "Board fact.", "Board advice", "### Other",
            "Linked only.", "### UI", "UI fact.", "UI advice")
        .doesNotContain("Guide for", "### Empty", "### Help");
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    final RenderedPrompt disabled = prompts.render(PromptType.DESIGN, input);
    assertThat(disabled.text()).containsOnlyOnce("Guide for Board").containsOnlyOnce("Guide for UI")
        .containsOnlyOnce("Guide for Help").doesNotContain("### Empty", "### Other",
            "#### Approved Product facts", "#### Product references", "#### Advisory Lesson",
            "Board fact.", "Board advice", "\nproductKnowledge:", "\nlessons:");
    assertThat(disabled.suppliedKnowledge()).isEmpty();
  }

  @Test
  void leavesExplicitCustomBlocksInPlaceWhenImportingCommonInstructions() throws IOException {
    final TicketId id = create().id();
    memories.createProduct("Rule", List.of("UI"), "UI fact.");
    memories.saveCategoryInstructions("UI", "UI description", "");
    store.categories().add(id, "UI", "Editor");
    prompts.templates().save(PromptType.DESIGN, """
        ${commonInstructions}
        Data[${fullTicket}]
        Rules[${categoryInstructions}]
        """);
    assertThat(prompts.render(PromptType.DESIGN, new PromptInput.Saved(id)).text())
        .containsSubsequence("Data[", "productKnowledge:", "UI fact.", "Rules[", "UI description")
        .containsOnlyOnce("UI fact.").containsOnlyOnce("UI description");
  }

  @Test
  void followsMergedCategoryIdentityAndKeepsCustomSelectionsAndHistory() throws IOException {
    memories = MemoryService.products(checkout);
    store.resolveCategoriesWith(memories);
    final TicketId id = create().id();
    final PromptInput.Saved input = new PromptInput.Saved(id);
    final MemoryDbo fact = memories.createProduct("Limit", List.of("Old"), "1234");
    memories.createCategory("New");
    memories.saveCategoryInstructions("New", "Current instructions", "");
    store.categories().add(id, "Old", "Editor");
    final PromptType type = PromptType.DESIGN;
    final String original = "Previously saved\nproductKnowledge:\n  facts: []\n";
    final TicketPromptRequestDbo saved = store.prompts().create(id, type, ENGINE, original,
        Optional.empty());
    memories.mergeCategory("Old", "", "", "New");
    final LessonDbo lesson = new LessonService(checkout, memories)
        .create("Advice", "Details", List.of("New"), Optional.empty());
    settings = settings.toBuilder().maxFactCharacters(Optional.of(4)).build();
    assertThat(prompts.render(type, input).text()).containsSubsequence("### New",
        "Current instructions", "#### Approved Product facts", fact.entryId().toString(),
        "1234", "#### Advisory Lesson references", "Advice").doesNotContain("### Old");
    settings = settings.toBuilder().maxFactCharacters(Optional.of(3)).build();
    assertThat(prompts.render(type, input).text()).containsSubsequence("### New",
        "#### Product references", fact.entryId().toString(), "Limit")
        .doesNotContain("#### Approved Product facts", "content: \"1234\"");
    prompts.templates().save(type, "${fullTicket.memories.references}|${lessons.references}");
    final RenderedPrompt custom = prompts.render(type, input);
    assertThat(custom.text()).containsSubsequence(fact.entryId().toString(), "Limit", "|",
        lesson.entryId().toString(), "Advice").doesNotContain("Current instructions", "Details");
    assertThat(custom.suppliedKnowledge().orElseThrow())
        .containsExactlyInAnyOrder(fact.entryId(), lesson.entryId());
    assertThat(store.prompts().find(id, saved.id()).orElseThrow().message()).isEqualTo(original);
  }
}

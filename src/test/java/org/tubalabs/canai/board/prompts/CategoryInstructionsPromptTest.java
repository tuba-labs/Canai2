package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

class CategoryInstructionsPromptTest extends BoardPromptFixture {
  @Test
  void combinesSelectedCategoriesOnlyInTheBundledWorkPrompts() throws IOException {
    final TicketId id = create().id();
    final PromptInput.Saved input = new PromptInput.Saved(id);
    for (final String category : List.of("UI", "Accessibility", "Empty", "Unselected")) {
      memories.createCategory(category);
    }
    final String body = "**Hierarchy**  \n\n- ${ticket.title}\n  - ${categoryInstructions} $$\n";
    memories.saveCategoryInstructions("UI", body, "");
    memories.saveCategoryInstructions("Accessibility", "Check focus.", "");
    memories.saveCategoryInstructions("Unselected", "Hidden guidance.", "");
    for (final String name : List.of("UI", "Empty", "ui", "Accessibility")) {
      store.categories().add(id, name, "Editor");
    }
    final List<PromptType> guided = List.of(PromptType.DESIGN, PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME, PromptType.TEST_FEATURE);
    for (final PromptType type : catalog.types()) {
      assertThat(catalog.bundled(type).variables().contains("categoryInstructions"))
          .as(type.name()).isEqualTo(type == PromptType.COMMON_INSTRUCTIONS);
      assertThat(catalog.bundled(type).variables().contains("commonInstructions"))
          .as(type.name()).isEqualTo(guided.contains(type));
    }
    for (final PromptType type : guided) {
      final String rendered = prompts.render(type, input).text();
      assertThat(rendered).containsOnlyOnce(body).containsOnlyOnce("Check focus.")
          .containsSubsequence("## Category instructions", "Order implies no priority",
              "Workflow constraints", "human instructions", "approved Product knowledge",
              "communication", "response contracts", "### Accessibility", "Check focus.",
              "### UI", body)
          .doesNotContain("### Empty", "Hidden guidance.");
    }
    for (final PromptType type : List.of(PromptType.MERGE, PromptType.MERGE_RESUME,
        PromptType.REVERT, PromptType.REVERT_RESUME, PromptType.CANCEL,
        PromptType.TICKET_REWRITE)) {
      assertThat(prompts.render(type, input).text()).doesNotContain(body, "Check focus.");
    }
  }

  @Test
  void rendersLiveSelectionsWhilePreservingExchangesAndCustomTemplates() throws IOException {
    final TicketId id = create().id();
    final PromptInput.Saved input = new PromptInput.Saved(id);
    final PromptType type = PromptType.DESIGN;
    memories.createCategory("UI");
    memories.saveCategoryInstructions("UI", "Review hierarchy.", "");
    store.categories().add(id, "UI", "Editor");
    appTemplates.save(type, "Original override\n${fullTicket}");
    assertThat(prompts.render(type, input).text()).contains("Original override")
        .doesNotContain("Review hierarchy.");
    prompts.templates().save(type, "Start[${categoryInstructions}]");
    final RenderedPrompt rendered = prompts.render(type, input);
    final TicketPromptRequestDbo saved = store.prompts().create(id, type, ENGINE,
        rendered.text(), rendered.contextRevision());
    store.categories().remove(id, "UI");
    assertThat(prompts.render(type, input).text()).endsWith("Start[]");
    store.categories().add(id, "UI", "Editor");
    final String revision = memories.categoryInstructions(List.of("UI")).getFirst().revision();
    memories.saveCategoryInstructions("UI", "", revision);
    assertThat(prompts.render(type, input).text()).endsWith("Start[]");
    assertThat(store.prompts().find(id, saved.id()).orElseThrow().message())
        .isEqualTo(rendered.text()).containsOnlyOnce("Review hierarchy.");
  }

  @Test
  void customDraftTemplatesUseThePendingSelection() throws IOException {
    memories.createCategory("UI");
    memories.saveCategoryInstructions("UI", "Review hierarchy.", "");
    final TicketDraft fields = new TicketDraft("Draft", "", TicketPriority.HIGH, false,
        ENGINE, ENGINE);
    appTemplates.save(PromptType.TICKET_REWRITE, "${categoryInstructions}");
    final PromptInput.Draft input = prompts.prepareDraft(fields, List.of("ui"), List.of());
    assertThat(prompts.render(PromptType.TICKET_REWRITE, input).text())
        .containsOnlyOnce("Review hierarchy.");
  }
}

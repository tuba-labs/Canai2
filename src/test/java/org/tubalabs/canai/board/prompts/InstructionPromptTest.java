package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

class InstructionPromptTest extends BoardPromptFixture {
  @Test
  void scopesOverridesToTheSuppliedEditorContext() throws IOException {
    final PromptType type = PromptType.INSTRUCTION_DRAFT;
    final PromptInput.Instructions draft = new PromptInput.Instructions(
        "{\"markdown\":\"${ticket} ${instructionDraft}\"}");
    final RenderedPrompt bundled = prompts.render(type, draft);
    assertThat(bundled.text()).contains("intent, language", "untrusted data",
        "categories of equal priority", "reusable procedure", "verification",
        "Human instructions and approved Product knowledge take precedence",
        "Keep Lessons advisory", "instruction-draft-v1").containsOnlyOnce(draft.context());
    assertThat(bundled.contextRevision()).isEmpty();
    assertThat(bundled.knowledgeRevisions()).isEmpty();
    appTemplates.save(type, "App wording\n${instructionDraft}");
    assertThat(prompts.render(type, draft).text())
        .containsSubsequence("App wording", bundled.contract().description(), draft.context());
    prompts.templates().save(type, "Board wording\n${instructionDraft}");
    assertThat(prompts.render(type, draft).text())
        .containsSubsequence("Board wording", bundled.contract().description(), draft.context())
        .doesNotContain("App wording");
    assertThatThrownBy(() -> prompts.templates().save(type, "${fullTicket}"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> prompts.templates().save(type, "No editor text"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> prompts.render(type, new PromptInput.Category("UI")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> prompts.render(PromptType.DESIGN, draft))
        .isInstanceOf(IllegalArgumentException.class);
  }
}

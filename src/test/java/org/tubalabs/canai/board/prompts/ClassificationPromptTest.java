package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

class ClassificationPromptTest extends BoardPromptFixture {
  @Test
  void keepsTheWholeCatalogWithoutUsingItOrFieldLabelsAsEvidence() throws IOException {
    final TicketId id = store.tickets().createTicket(new TicketDraft("Tune SandMaster",
        "Adjust the attack delay.", TicketPriority.HIGH, false, ENGINE, ENGINE)).id();
    memories.createCategory("Enemy-SandMaster");
    memories.createCategory("Effects");
    memories.saveCategoryInstructions("Enemy-SandMaster", "Aliases: Brukawearer, Effects", "");
    memories.saveCategoryInstructions("Effects", "Aliases: title, description, Sand", "");
    store.comments().add(id, "Tester", "Brukawearer");
    for (final boolean implementation : List.of(false, true)) {
      final RenderedPrompt prompt = render(id, implementation);
      assertThat(prompt.text()).contains("Enemy-SandMaster", "Effects", "Tune SandMaster")
          .doesNotContain("alternateNames", "Brukawearer");
      assertThat(prompt.validateReply("{\"categories\":[\"Enemy-SandMaster\"]}"))
          .isEqualTo(new PromptReply.Classification(List.of("Enemy-SandMaster")));
    }
  }

  @Test
  void matchesIndividualNamesOnlyInFieldsAvailableAtThatStage() throws IOException {
    final TicketId id = store.tickets().createTicket(new TicketDraft("Add support for Dune",
        "King controls (c++).", TicketPriority.HIGH, false, ENGINE, ENGINE)).id();
    store.goals().add(id, 1, "Tester", "Find the sand walker.");
    store.design().saveDesign(id, "Use Brukawearer's movement.");
    memories.createCategory("Movement");
    memories.saveCategoryInstructions("Movement",
        "Aliases: Dune King, C++, Sand Walker, Brukawearer, Runner", "");
    assertThat(render(id, false).text()).containsSubsequence("alternateNames", "Movement",
        "C++", "Sand Walker").doesNotContain("Dune King", "Brukawearer", "Runner");
    assertThat(render(id, true).text()).containsSubsequence("alternateNames", "Movement",
        "C++", "Sand Walker", "Brukawearer").doesNotContain("Dune King", "Runner");
  }

  private RenderedPrompt render(TicketId id, boolean implementation) throws IOException {
    return prompts.render(PromptType.TICKET_CLASSIFICATION,
        new PromptInput.Classification(id, implementation, memories.listCategories()));
  }
}

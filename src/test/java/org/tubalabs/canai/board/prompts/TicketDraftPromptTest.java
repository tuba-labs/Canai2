package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class TicketDraftPromptTest extends BoardPromptFixture {
  private final String reference = "${attachment:" + UUID.randomUUID() + "}";
  private final String notes = "Export CSV. Only visible rows. Include headers? See " + reference;

  @Test
  void proposalsKeepUnresolvedDecisionsAndAttachmentSyntax() throws IOException {
    final PromptInput input = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), notes);
    assertThat(checkDefaultsAndOverrides(PromptType.INVESTIGATION_TO_TICKETS, input))
        .contains("**Open questions**", "${attachment:UUID}", "latest corrections");
  }

  @Test
  void rewritesKeepReferencesAndOnlySuggestMissingGoals() throws IOException {
    final TicketDraft ticket = new TicketDraft("Export", notes, TicketPriority.HIGH, false,
        ENGINE, ENGINE);
    final PromptInput input = prompts.prepareDraft(ticket, List.of(), List.of("CSV opens."));
    assertThat(checkDefaultsAndOverrides(PromptType.TICKET_REWRITE, input))
        .contains("exact attachment references", "open questions", "CSV opens.",
            "Omit proposedTestableGoals unless adding missing goals");
  }

  private String checkDefaultsAndOverrides(PromptType type, PromptInput input) throws IOException {
    final String bundled = prompts.render(type, input).text();
    assertThat(bundled).contains("description concise", "Lead with the desired outcome",
        "constraints in short bullets", "Omit repetition and unnecessary background",
        "essential requirements", "each testable goal brief", "independently verifiable",
        "one observable result", "Only visible rows", "Include headers?", reference);

    appTemplates.save(type, "App draft instructions");
    assertThat(prompts.render(type, input).text()).contains("App draft instructions")
        .doesNotContain("Lead with the desired outcome");
    prompts.templates().save(type, "Board draft instructions");
    assertThat(prompts.render(type, input).text()).contains("Board draft instructions")
        .doesNotContain("App draft instructions", "Lead with the desired outcome");
    assertThat(appTemplates.get(type).text()).isEqualTo("App draft instructions");
    assertThat(prompts.templates().get(type).text()).isEqualTo("Board draft instructions");
    return bundled;
  }
}

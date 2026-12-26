package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.prompts.BoardPromptService.ChatTools;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.GoalContract;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;

class PromptSizeTest extends BoardPromptFixture {
  @Test
  void productGuidanceFitsThePreviousBudgetOnFirstAndResumedTurns() throws IOException {
    final PromptInput.Saved ticket = new PromptInput.Saved(create().id());
    final PromptInput.Investigation chat = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), "Question");
    final List<RenderedPrompt> revised = suggestionPrompts(ticket, chat);
    final String previous = """
        Product knowledge (PRODUCT) captures domain rules, user expectations and exceptions.
        What could a competent developer reasonably decide differently without the user's input?
        Keep choices that would still matter if the product were rebuilt from scratch. State the
        expected outcome in the users' vocabulary and include the rationale when supported.

        Routine correctness, implementation details and technical safeguards alone do not qualify.
        For reliability and recovery, keep only explicit choices between user-visible outcomes.
        Exclude obvious defects and alternative ways to implement the same outcome.""";
    appTemplates.save(PromptType.PRODUCT_KNOWLEDGE, previous);
    final List<RenderedPrompt> original = suggestionPrompts(ticket, chat);
    for (int i = 0; i < revised.size(); i++) {
      final RenderedPrompt prompt = revised.get(i);
      final String before = original.get(i).text().replace("\r\n", "\n");
      final String after = prompt.text().replace("\r\n", "\n");
      assertThat(prompt.text()).containsOnlyOnce(catalog.productCriteria());
      assertThat(before).containsOnlyOnce(previous);
      assertThat(after).doesNotContain("900 ms", "120 ms", "200 ms", "Use a local cache only",
          "Keep the board usable during refresh", "Refresh should work correctly");
      assertThat(bytes(after)).as(prompt.type().name()).isLessThanOrEqualTo(bytes(before));
      assertThat(prompt.contract().schema()).isEqualTo(original.get(i).contract().schema());
    }
  }

  private List<RenderedPrompt> suggestionPrompts(PromptInput.Saved ticket,
      PromptInput.Investigation chat) throws IOException {
    return List.of(
        prompts.discussion(chat, ChatTools.BOARD, false, false, Optional.empty()),
        prompts.discussion(chat, ChatTools.BOARD, true, false, Optional.empty()),
        prompts.render(PromptType.IMPLEMENTATION, ticket),
        prompts.render(PromptType.IMPLEMENTATION_RESUME, ticket));
  }

  @Test
  void compareRenderedInputs() throws IOException {
    final TicketDbo ticket = create();
    store.tickets().saveTicket(ticket.toBuilder().aiTests(true).build());
    for (int index = 1; index <= 15; index++) {
      store.goals().add(ticket.id(), index - 1, "Tester",
          "Check that the original selection survives a refresh in scenario " + index);
    }
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION, PromptType.DESIGN,
        PromptType.TEST_FEATURE, PromptType.IMPLEMENTATION_RESUME)) {
      final RenderedPrompt prompt = prompts.render(type, new PromptInput.Saved(ticket.id()));
      measure(prompt, "testingBranch: ");
      if (type.integratesTesting()) {
        assertThat(GoalContract.goals(prompt.text(), ReplyKind.IMPLEMENTATION))
            .hasSize(15).allSatisfy((id, goal) -> assertThat(prompt.text())
                .containsOnlyOnce(id.toString()).containsOnlyOnce(goal + "\""));
        assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt.text()).schema())
            .isEqualTo(prompt.contract().schema());
      }
    }
    final PromptInput.Investigation chat = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), "Question");
    measure(prompts.render(PromptType.INVESTIGATION_INTERVIEW, chat), "## Final reply");
    measure(prompts.discussion(chat, ChatTools.BOARD, false, false,
        Optional.empty()), "## Final reply");
  }

  @Test
  void oldConsumersComposeWithoutRepeatingContextOrRequiringKnowledge() throws IOException {
    final TicketDbo ticket = create();
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id());
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME, PromptType.TEST_FEATURE)) {
      assertThat(prompts.render(type, input).text()).containsOnlyOnce("## Ticket context")
          .containsOnlyOnce("id: \"" + ticket.id().value()).doesNotContain("## Board knowledge");
    }
    appTemplates.save(PromptType.IMPLEMENTATION_RESUME, """
        ${commonInstructions}
        testingBranch: `${testingBranch}`
        ${fullTicket}
        ${testResults}
        ${operation}
        ${categoryInstructions}
        """);
    assertThat(prompts.render(PromptType.IMPLEMENTATION_RESUME, input).text())
        .containsOnlyOnce("testingBranch:").containsOnlyOnce("id: \"" + ticket.id().value())
        .containsOnlyOnce("testResults:").containsOnlyOnce("\noperation:");
    assertThat(prompts.wantsRepository(PromptType.IMPLEMENTATION)).isTrue();
    assertThat(prompts.wantsRepository(PromptType.INVESTIGATION)).isTrue();
    prompts.templates().save(PromptType.COMMON_INSTRUCTIONS, "Custom guidance");
    assertThat(prompts.wantsRepository(PromptType.IMPLEMENTATION)).isFalse();
    prompts.templates().save(PromptType.INVESTIGATION, "Only ${message}");
    assertThat(prompts.wantsRepository(PromptType.INVESTIGATION)).isFalse();
  }

  private static void measure(RenderedPrompt prompt, String start) {
    final String text = prompt.text();
    final String format = prompt.contract().description();
    final String instructions = text.replace(format, "");
    assertThat(text).contains(format, start);
    System.out.printf("MEASURE %s %d %d %d%n", prompt.type(), bytes(format),
        bytes(instructions.substring(0, instructions.indexOf(start))), bytes(text));
  }

  private static int bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8).length;
  }
}

package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

class BoardPromptServiceTest extends BoardPromptFixture {
  @Test
  void rendersAllRegisteredOperationsWithoutExecutionOrTicketWrites() throws Exception {
    final TicketDbo ticket = create();
    final PromptInput.Saved saved = new PromptInput.Saved(ticket.id());
    final List<PromptType> types = prompts.templates().list();
    assertThat(types).containsExactlyInAnyOrder(
        PromptType.TICKET_REWRITE, PromptType.CATEGORY_CHECK, PromptType.DESIGN,
        PromptType.IMPLEMENTATION, PromptType.IMPLEMENTATION_RESUME,
        PromptType.MERGE, PromptType.MERGE_RESUME, PromptType.REVERT, PromptType.REVERT_RESUME);
    for (final PromptType type : types) {
      final PromptInput input = type == PromptType.CATEGORY_CHECK
          ? new PromptInput.Category("Board") : saved;
      final RenderedPrompt rendered = prompts.render(type, input);
      assertThat(rendered.type()).isEqualTo(type);
      assertThat(rendered.text()).contains(rendered.contract().schema());
      assertThatThrownBy(() -> rendered.validateReply("{}"))
          .isInstanceOf(InvalidPromptReplyException.class);
      if (type != PromptType.TICKET_REWRITE && type != PromptType.CATEGORY_CHECK) {
        assertThat(rendered.validateReply("""
            {"outcome":"needs_input","questions":["A?","B?"],"progress":"Checkpoint"}
            """)).isInstanceOf(PromptReply.Questions.class);
      }
    }
    assertThat(store.prompts().history(ticket.id())).isEmpty();
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    verify(harness, never()).start(any());
  }

  @Test
  void givesDraftsReusableCandidatesAndAllocatesTheFinalIdAtRegistration() throws IOException {
    final TicketDraft fields = new TicketDraft("", "Rough draft", TicketPriority.HIGH, false,
        ENGINE, ENGINE, "layout");
    final PromptInput.Draft draft = prompts.prepareDraft(fields, List.of("Board"), List.of("Goal"));
    final TicketId candidate = draft.ticket().candidateId().orElseThrow();
    assertThat(prompts.prepareDraft(draft.ticket(), draft.categories(), draft.testableGoals()))
        .isEqualTo(draft);
    prompts.templates().save(PromptType.TICKET_REWRITE,
        "${ticket.id}|${ticket.branchName}|${ticket.createdAgo}|${ticket.lastEditedAgo}");
    assertThat(prompts.render(PromptType.TICKET_REWRITE, draft).text())
        .startsWith(candidate + "|canai/" + candidate + "_layout|null|null");
    assertThat(store.tickets().listActive()).isEmpty();
    final TicketDraft named = draft.ticket().toBuilder().title("Registered").build();
    final TicketDbo first = store.register(named, List.of(), List.of(), List.of(), "Editor");
    assertThat(first.id()).isEqualTo(candidate);
    final TicketDbo second = store.register(named, List.of(), List.of(), List.of(), "Editor");
    assertThat(second.id()).isNotEqualTo(candidate);
    assertThat(second.branchName()).isEqualTo("canai/" + second.id() + "_layout");
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.DONE).build());
    final TicketDbo third = store.register(named, List.of(), List.of(), List.of(), "Editor");
    assertThat(third.id()).isNotIn(candidate, second.id());
    assertThat(store.tickets().find(candidate)).get().extracting(TicketDbo::status)
        .isEqualTo(TicketStatus.DONE);
    assertThatThrownBy(() -> prompts.render(PromptType.DESIGN, draft))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void categoryChecksAcceptOnlyTheCatalogSuppliedToThatRequest() throws IOException {
    final PromptInput.Category category = new PromptInput.Category("Layouts");
    memories.createCategory("Layout");
    prompts.templates().save(PromptType.CATEGORY_CHECK, "${categoryText}\n${allCategories}");
    final RenderedPrompt first = prompts.render(PromptType.CATEGORY_CHECK, category);
    assertThat(first.text()).startsWith("Layouts\n").contains("Layout");
    memories.createCategory("Layouts");
    final String match = "{\"existingCategory\":\"Layouts\"}";
    assertThatThrownBy(() -> first.validateReply(match))
        .isInstanceOf(InvalidPromptReplyException.class);
    assertThat(prompts.render(PromptType.CATEGORY_CHECK, category).validateReply(match))
        .isEqualTo(new PromptReply.Category(Optional.of("Layouts")));
    assertThatThrownBy(() -> prompts.render(PromptType.IMPLEMENTATION, category))
        .isInstanceOf(IllegalArgumentException.class);
  }
}

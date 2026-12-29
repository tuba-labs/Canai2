package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.tubalabs.canai.board.prompts.BoardPromptService.ChatTools;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptUsage;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview.Choice;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplates;

class SharedFragmentsTest extends BoardPromptFixture {
  private final FileSystem files = Jimfs.newFileSystem(Configuration.unix());

  @RegisterExtension
  final BeforeEachCallback promptCheckout = context ->
      checkout = Files.createDirectory(files.getPath("/board"));

  @AfterEach
  void close() throws IOException {
    files.close();
  }

  @Test
  void everyFragmentIsIndependentAndCannotRunOrImportTicketData() throws IOException {
    final PromptInput input = new PromptInput.Saved(create().id());
    final PromptTemplates board = prompts.templates();
    for (final PromptType type : catalog.types().stream().filter(PromptType::fragment).toList()) {
      assertThat(catalog.operations()).noneMatch(type::equals)
          .anyMatch(consumer -> PromptUsage.parts(consumer).containsKey(type));
      assertThatThrownBy(() -> prompts.render(type, input))
          .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cannot run");
      appTemplates.save(type, "App " + type);
      assertThat(board.get(type).text()).isEqualTo("App " + type);
      board.save(type, "Board " + type);
      assertThat(service(CLOCK).templates().get(type).text()).isEqualTo("Board " + type);
      assertThatThrownBy(() -> board.save(type, "${commonInstructions}"))
          .isInstanceOf(IllegalArgumentException.class);
      if (type != PromptType.COMMON_INSTRUCTIONS) {
        assertThatThrownBy(() -> board.save(type, "${fullTicket}"))
            .isInstanceOf(IllegalArgumentException.class);
      }
      assertThatThrownBy(() -> board.save(type, "## Final reply (implementation-v10)"))
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(board.get(type).text()).isEqualTo("Board " + type);
      board.apply(type, board.review(type).revision(), Choice.USE_BUNDLED, "${bad}");
      assertThat(board.get(type).text()).isEqualTo(catalog.bundled(type).text());
      board.apply(type, board.review(type).revision(), Choice.INHERIT, "");
      assertThat(board.get(type).text()).isEqualTo("App " + type);
      appTemplates.reset(type);
    }
  }

  @Test
  void independentEditsRespectConditionsHistoryAndCapturedContracts() throws IOException {
    final TicketDbo ticket = create();
    store.tickets().saveTicket(ticket.toBuilder().aiTests(true).build());
    store.goals().add(ticket.id(), 0, "Editor", "Keep fields");
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id());
    final PromptType resume = PromptType.IMPLEMENTATION_RESUME;
    final RenderedPrompt original = prompts.render(resume, input);
    final TicketPromptRequestDbo saved = store.prompts().create(ticket.id(), resume, ENGINE,
        original.text(), original.contextRevision());
    final RenderedPrompt rewrite = prompts.render(PromptType.TICKET_REWRITE, input);
    appTemplates.save(PromptType.BOARD_KNOWLEDGE, "App facts");
    appTemplates.save(PromptType.AI_TESTS, "App verification");
    prompts.templates().save(PromptType.KNOWLEDGE_SUGGESTIONS, "Board limit ${maxFactCharacters}");
    prompts.templates().save(PromptType.PUBLICATION, "Publish $${ticket.id}");
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.TEST_FEATURE)) {
      assertThat(prompts.render(type, input).text()).containsOnlyOnce("App facts")
          .doesNotContain("Board limit", "App verification", "Publish ${ticket.id}");
    }
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION, resume)) {
      final RenderedPrompt now = prompts.render(type, input);
      assertThat(now.text()).containsSubsequence("Publish ${ticket.id}", "App verification",
          "App facts", "Board limit " + settings.factLimit(), "## Final reply", ticket.id().value())
          .containsOnlyOnce("App facts").containsOnlyOnce("Board limit");
      assertThat(now.contract().schema()).isEqualTo(original.contract().schema());
      assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, now.text()).schema())
          .isEqualTo(original.contract().schema());
      assertThatThrownBy(() -> now.validateReply("{}"))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
    assertThat(prompts.render(PromptType.TICKET_REWRITE, input).text()).isEqualTo(rewrite.text());
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    assertThat(prompts.render(resume, input).text()).doesNotContain("App facts", "Board limit");
    assertThat(store.prompts().find(ticket.id(), saved.id()).orElseThrow()).isEqualTo(saved);
  }

  @Test
  void legacyCommonTextStaysOnDiskAndBoardKnowledgeExpandsOnce() throws IOException {
    final String legacy = catalog.bundled(PromptType.COMMON_INSTRUCTIONS).text()
        .replace("${boardKnowledge}", catalog.bundled(PromptType.BOARD_KNOWLEDGE).text().strip());
    appTemplates.save(PromptType.COMMON_INSTRUCTIONS, "Legacy instructions\n" + legacy);
    final PromptInput.Saved input = new PromptInput.Saved(create().id());
    prompts.templates().save(PromptType.BOARD_KNOWLEDGE, "Literal $${ticket.id}");
    assertThat(prompts.render(PromptType.DESIGN, input).text())
        .containsOnlyOnce("Literal ${ticket.id}").containsOnlyOnce("Legacy instructions")
        .containsOnlyOnce("## Final reply").doesNotContain("Lookups are optional");
    assertThat(appTemplates.get(PromptType.COMMON_INSTRUCTIONS).text())
        .isEqualTo("Legacy instructions\n" + legacy);
    appTemplates.save(PromptType.COMMON_INSTRUCTIONS, "${boardKnowledge}");
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    assertThat(prompts.render(PromptType.DESIGN, input).text())
        .contains("Knowledge is disabled", input.id().value()).doesNotContain("Literal");
  }

  @Test
  void sequentialItemsHaveTheirOwnGuidanceAndKeepTheirContract() throws IOException {
    final TicketDraft draft = new TicketDraft("Steps", "Plan\n## Ordered subtasks\nCheck",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().type(TicketType.SEQUENTIAL).build();
    final TicketDbo ticket = store.register(draft, List.of(), List.of(), List.of(), "Editor");
    final PromptInput.Saved item = new PromptInput.Saved(ticket.id());
    appTemplates.save(PromptType.SEQUENTIAL_SUBTASKS, "Only this item");
    prompts.templates().save(PromptType.IMPLEMENTATION_REPORT, "Only after completion");
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME)) {
      final RenderedPrompt prompt = prompts.render(type, item);
      assertThat(prompt.text()).containsOnlyOnce("Only this item")
          .doesNotContain("Only after completion", "## Git", "## Knowledge suggestions");
      assertThat(prompt.contract().sequential()).isTrue();
    }
  }

  @Test
  void changedDefaultsUseIndependentReviewBaselines() throws IOException {
    final PromptType type = PromptType.QUESTION_GUIDANCE;
    appTemplates.save(type, "Keep this");
    Files.writeString(checkout.resolve("prompts/.baselines").resolve(type.filename()), "Earlier");
    assertThat(appTemplates.updates()).containsExactly(type);
    assertThat(appTemplates.review(type).reviewedDefault()).contains("Earlier");
    assertThat(prompts.templates().updates()).isEmpty();
    appTemplates.apply(type, appTemplates.review(type).revision(), Choice.KEEP, "");
    assertThat(appTemplates.updates()).isEmpty();
    assertThat(prompts.templates().get(type).text()).isEqualTo("Keep this");
  }

  @Test
  void directsRemovalsToVerifiedEntriesOnFirstAndResumedTurns() throws IOException {
    final TicketDbo ticket = create();
    store.tickets().saveTicket(ticket.toBuilder().aiTests(true).build());
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id());
    final PromptInput.Investigation chat = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), "Retire the weekly digest rule.");
    final List<RenderedPrompt> turns = List.of(
        prompts.render(PromptType.IMPLEMENTATION, input),
        prompts.render(PromptType.IMPLEMENTATION_RESUME, input),
        prompts.discussion(chat, ChatTools.BOARD, false, false, Optional.empty()),
        prompts.discussion(chat, ChatTools.BOARD, true, false, Optional.empty()));
    for (final RenderedPrompt turn : turns) {
      assertThat(turn.text().replaceAll("\\s+", " ")).as(turn.type().name())
          .contains("verify the entry's kind, UUID and full text",
              "Without a verified match, omit the removal",
              "Never put removal requests in new or replacement entries",
              "use `update`", "Use `remove` only when the entire entry is obsolete",
              "`proposedProductKnowledge` for Products", "`lessons` for Lessons");
      if (turn.type() == PromptType.INVESTIGATION) {
        assertThat(turn.text()).contains("Use saveRequest only for a single new entry");
      }
    }
  }

  @Test
  void discoveryOmitsRemovalRequestsAndRegularReviewsCanTargetObsoleteEntries()
      throws IOException {
    final RenderedPrompt regular = prompts.render(PromptType.DREAMING,
        new PromptInput.Dream("Clean up"));
    final RenderedPrompt deep = prompts.render(PromptType.DREAMING,
        new PromptInput.Dream("Discovery", true));
    final RenderedPrompt products = prompts.render(PromptType.PRODUCT_DISCOVERY,
        new PromptInput.Discovery("Reports"));
    assertThat(regular.text()).contains("REMOVE only a wholly obsolete entry");
    for (final RenderedPrompt turn : List.of(deep, products)) {
      assertThat(turn.text()).contains("Keep removal requests out of entry text")
          .doesNotContain("REMOVE only", "operation:\"remove\"");
    }
  }

  @Test
  void resumedDiscussionsReloadOnlyApplicableInstructions() throws IOException {
    final PromptInput.Investigation chat = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), "Continue");
    final RenderedPrompt first = prompts.discussion(chat, ChatTools.BOARD, false, false,
        Optional.empty());
    appTemplates.save(PromptType.INVESTIGATION_PROGRESS, "Current progress");
    prompts.templates().save(PromptType.TICKET_DRAFTS, "Board draft instructions");
    prompts.templates().save(PromptType.PRODUCT_EVIDENCE, "Board proposal evidence");
    final RenderedPrompt resumed = prompts.discussion(chat, ChatTools.BOARD, true, false,
        Optional.empty());
    assertThat(resumed.text()).containsOnlyOnce("Current progress")
        .containsOnlyOnce("Board draft instructions").containsOnlyOnce("Board proposal evidence");
    assertThat(resumed.contract().schema()).isEqualTo(first.contract().schema());
    assertThat(prompts.discussion(chat, ChatTools.NONE, true, false, Optional.empty()).text())
        .containsOnlyOnce("Current progress")
        .doesNotContain("Board draft instructions", "Board proposal evidence");
  }
}

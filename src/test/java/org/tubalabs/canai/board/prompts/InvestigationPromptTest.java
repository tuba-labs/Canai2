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
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.prompts.BoardPromptService.ChatTools;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptInput.Investigation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

class InvestigationPromptTest extends BoardPromptFixture {
  private final UUID thread = UUID.randomUUID();
  private InvestigationStore chats;
  private UUID id;
  private FileSystem files;

  @RegisterExtension
  final BeforeEachCallback chatCheckout = context -> {
    if (!context.getTags().contains("native-filesystem")) {
      files = Jimfs.newFileSystem(Configuration.unix());
      checkout = Files.createDirectory(files.getPath("/board"));
    }
  };

  @AfterEach
  void closeCheckout() throws IOException {
    if (files != null) {
      files.close();
    }
  }

  private void startCategoryChat() throws IOException {
    chats = new InvestigationStore(checkout);
    id = chats.create("Questions").id();
    memories.createCategory("UI");
    memories.saveCategoryInstructions("UI", "First guidance.", "");
  }

  @Test
  void asksBeforeGivingUpOnVerificationOnFreshAndResumedTurns() throws IOException {
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "Can you verify this in the app?");
    for (final ChatTools access : ChatTools.values()) {
      for (final boolean resume : List.of(false, true)) {
        final RenderedPrompt chat = prompts.discussion(input, access, resume, resume,
            Optional.empty());
        assertThat(chat.text().replaceAll("\\s+", " "))
            .contains("read-only by default", "Run permitted inspections directly",
                "Before declaring verification impossible, request one-time approval",
                "require_escalated", "purpose and likely effects", "neither YOLO nor an MCP",
                "private data", "retry a declined command", "Continue after either decision",
                "Report actual results and remaining limitations")
            .doesNotContain("Never write files.");
        assertThat(chat.validateReply("{\"answer\":\"Declined. App state unverified.\"}"))
            .isInstanceOf(PromptReply.Answer.class);
      }
    }
    for (final PromptType type : List.of(PromptType.INVESTIGATION_INTERVIEW,
        PromptType.INVESTIGATION_TO_TICKETS)) {
      assertThat(prompts.render(type, input).text()).doesNotContain("require_escalated");
    }
  }

  @Test
  void distinguishesOrderedWorkFromIndependentTicketsWhenDraftsAreAvailable()
      throws IOException {
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "Draft the work we discussed.");
    final String reviewed = prompts.render(PromptType.INVESTIGATION_TO_TICKETS, input).text();
    final String first = prompts.discussion(input, ChatTools.BOARD, false, false,
        Optional.empty()).text();
    final String resumed = prompts.discussion(input, ChatTools.BOARD, true, false,
        Optional.empty()).text();
    assertThat(List.of(first, resumed, reviewed))
        .allSatisfy(text -> assertThat(text).doesNotContain("stage_ticket_drafts").contains(
            "one parent with work.type SEQUENTIAL", "## Ordered subtasks",
            "one raw item per line", "Never encode the sequence as ticket dependencies",
            "Keep IMPLEMENTATION", "merely mention subtasks", "independent tickets"));
    for (final ChatTools access : List.of(ChatTools.NONE, ChatTools.DOWNLOADS_ONLY)) {
      assertThat(prompts.discussion(input, access, true, false, Optional.empty()).text())
          .doesNotContain("stage_ticket_drafts", "SEQUENTIAL");
    }
  }

  @Test
  void keepsSaveCriteriaOnFollowUpsEvenWhenCategoryGuidanceIsReused() throws IOException {
    startCategoryChat();
    final String first = ask(Status.COMPLETED, "UI");
    final String resumed = ask(Status.COMPLETED, "UI");
    assertThat(first).contains("First guidance.");
    assertThat(resumed).doesNotContain("First guidance.");
    assertThat(List.of(first, resumed)).allSatisfy(text -> assertThat(text.replaceAll("\\s+", " "))
        .contains("Product knowledge (PRODUCT)", "Lessons (LESSON) are advisory",
            "Default to no Lesson", "Keep useful explanations in answer",
            "Omit saveRequest when neither kind qualifies", "The user decides.",
            "only when the entire entry is obsolete", "intentional requirements change",
            "Code disagreement alone may be a regression", "individual human confirmation",
            "why the conditions that made the advice useful no longer apply"));
  }

  @Test
  void separatesRefreshEvidenceFromTheRequirement() throws IOException {
    final String request = "Keep the board usable during refresh except during maintenance"
        + " so I can finish edits.";
    final String evidence = "Caching cut refresh from 900 ms to 120 ms.";
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), request + " " + evidence);
    final RenderedPrompt prompt = prompts.discussion(input, ChatTools.BOARD, false, false,
        Optional.empty());
    assertThat(prompt.text().replaceAll("\\s+", " ")).contains(
        "State the outcome in the user's words. Keep scope, exceptions and supported rationale.",
        "Put mechanisms, constraints, measurements and comparisons in evidence only unless "
            + "the user explicitly requires them.", input.message());
    final PromptReply.Answer answer = (PromptReply.Answer) prompt.validateReply("""
        {"answer":"%s","saveRequest":{"kind":"PRODUCT","category":"Board",
         "summary":"Editing during refresh","quote":"%s","source":"Chat",
         "justification":"Blocking edits during ordinary refresh would interrupt work.",
         "content":"%s"}}
        """.formatted(evidence, request, request));
    assertThat(answer.saveRequest().content()).isEqualTo(request)
        .doesNotContain("Caching", "900", "120", "faster");
  }

  @Test
  void explicitRefreshConstraintsSurviveInChatButInterviewsCannotProposeThem()
      throws IOException {
    final String request = "Use a local cache only. Refresh within 200 ms and at least"
        + " twice as fast as the previous release.";
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), request);
    final String reply = """
        {"answer":"Understood","saveRequest":{"kind":"PRODUCT","category":"Board",
         "summary":"Refresh limits","quote":"%s","source":"Chat",
         "justification":"Remote caching or meeting just one speed limit is ruled out.",
         "content":"%s"}}
        """.formatted(request, request);
    final RenderedPrompt chat = prompts.discussion(input, ChatTools.BOARD, true, false,
        Optional.empty());
    assertThat(chat.text()).contains("the user explicitly requires them", request);
    final PromptReply.Answer answer = (PromptReply.Answer) chat.validateReply(reply);
    assertThat(answer.saveRequest().content()).isEqualTo(request);

    final RenderedPrompt interview = prompts.render(PromptType.INVESTIGATION_INTERVIEW, input);
    assertThat(interview.text()).doesNotContain(catalog.productCriteria(), "saveRequest");
    assertThat(interview.validateReply("""
        {"answer":"Understood","questions":[]}
        """)).isInstanceOf(PromptReply.Interview.class);
    assertThatThrownBy(() -> interview.validateReply(
        reply.replace("\"saveRequest\"", "\"questions\":[],\"saveRequest\"")))
        .isInstanceOf(InvalidPromptReplyException.class);
  }

  @Test
  void genericExpectationsNeedNoProductSuggestion() throws IOException {
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "Refresh should work correctly.");
    final RenderedPrompt chat = prompts.discussion(input, ChatTools.BOARD, false, false,
        Optional.empty());
    assertThat(chat.text()).contains("Skip generic expectations", "Default to no Product proposal",
        input.message());
    assertThat(chat.validateReply("""
        {"answer":"No refresh policy was specified."}
        """)).isEqualTo(new PromptReply.Answer("No refresh policy was specified."));
  }

  @Test
  void removingOneRedundantFieldDoesNotJustifyAUniversalPersistenceRule() throws IOException {
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "We removed a redundant Title field. What does that imply for other fields?");
    for (final boolean resume : List.of(false, true)) {
      final RenderedPrompt prompt = prompts.discussion(input, ChatTools.BOARD, resume, false,
          Optional.empty());
      assertThat(prompt.text()).contains("Never infer a broader requirement "
          + "from a specific decision without supporting evidence.", input.message());
      assertThat(prompt.validateReply("""
          {"answer":"This decision only concerns Title."}
          """)).isEqualTo(new PromptReply.Answer("This decision only concerns Title."));
    }
  }

  @ParameterizedTest
  @CsvSource({"true, false", "false, true"})
  void privateAndDisabledDiscussionsExcludeSaveRequests(boolean privateChat, boolean disabled)
      throws IOException {
    settings = settings.toBuilder().knowledgeDisabled(disabled).build();
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "Question");
    final String request = """
        {"answer":"Review","saveRequest":{"kind":"PRODUCT","category":"Board",
        "summary":"Review changes","content":"Review all changes before applying them."}}
        """;
    for (final boolean resume : List.of(false, true)) {
      final ChatTools access = privateChat ? ChatTools.DOWNLOADS_ONLY : ChatTools.BOARD;
      final RenderedPrompt prompt = prompts.discussion(input, access, resume, false,
          Optional.empty());
      assertThat(prompt.text())
          .contains("DISCUSSION", "fileId", prompt.contract().description())
          .doesNotContain("base64", "inline files");
      assertThat(prompt.text()).doesNotContain("saveRequest", "stage_knowledge",
          "proposedProductKnowledge", "Reason for removal",
          "Product knowledge (PRODUCT)", "Default to no Lesson");
      assertThatThrownBy(() -> prompt.validateReply(request))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
  }

  @Test
  void disabledKnowledgeRetiresOldGuidanceAndPreservesCategoryInstructions() throws IOException {
    startCategoryChat();
    memories.createProduct("Policy", List.of("UI"), "Product sentinel");
    assertThat(ask(Status.COMPLETED, "UI")).contains("Product sentinel", "search_knowledge",
        "at most 50", "nextOffset as offset");
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.", "Knowledge is disabled")
        .doesNotContain("Product sentinel", "get_product_knowledge", "get_lesson",
            "search_knowledge", "nextOffset", "saveRequest");
    settings = settings.toBuilder().knowledgeDisabled(false).build();
    assertThat(ask(Status.COMPLETED, "UI")).contains("Product sentinel");
  }

  @Test
  void changedSharedGuidanceInvalidatesReuseOnTheSameThread() throws IOException {
    startCategoryChat();
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.");
    assertThat(ask(Status.COMPLETED, "UI")).doesNotContain("First guidance.");
    appTemplates.save(PromptType.INVESTIGATION_EXPERTISE, "New expertise rules");
    assertThat(ask(Status.COMPLETED, "UI")).contains("New expertise rules", "First guidance.");
    assertThat(ask(Status.COMPLETED, "UI")).doesNotContain("New expertise rules");
  }

  @Test
  void uncertainChangesCannotBeReusedOrLeftActive() throws IOException {
    startCategoryChat();
    assertThat(ask(Status.COMPLETED)).doesNotContain("category guidance",
        "First guidance.", "allCategories");
    assertThat(ask(Status.FAILED, "UI")).contains("First guidance.");
    assertThat(ask(Status.COMPLETED)).contains("Discard all earlier category guidance");
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.");
    assertThat(ask(Status.STOPPED)).contains("Discard all earlier category guidance");
    assertThat(ask(Status.COMPLETED, "UI")).contains("First guidance.");
    assertThat(ask(Status.COMPLETED, "UI")).doesNotContain("First guidance.");
  }

  @Test
  @Tag("native-filesystem")
  void retriesReloadTheSameCategoriesWithCurrentInstructions() throws IOException {
    startCategoryChat();
    ask(Status.COMPLETED, "UI");
    ask(Status.FAILED, "UI");
    final String previous = memories.categoryInstructions(List.of("UI")).getFirst().revision();
    memories.saveCategoryInstructions("UI", "Updated guidance.", previous);
    final TurnDbo retry = chats.retry(chats.read(id));
    assertThat(render(retry, Status.COMPLETED)).contains("Updated guidance.")
        .doesNotContain("First guidance.");
    assertThat(chats.read(id).categories()).containsExactly("UI");
    assertThat(ask(Status.COMPLETED, "UI")).doesNotContain("Updated guidance.");
  }

  private String ask(Status status, String... categories) throws IOException {
    final InvestigationMessage question = new InvestigationMessage(Kind.CHAT, "Question",
        List.of(), Optional.empty(), Optional.of(List.of(categories)));
    return render(chats.begin(chats.read(id), question), status);
  }

  private String render(TurnDbo turn, Status status) throws IOException {
    final Conversation chat = chats.read(id);
    final Investigation input = new Investigation("test", "a".repeat(40), Optional.empty(),
        List.of(), "Question");
    final InvestigationPrompt prompt = InvestigationPrompt.render(prompts, input, chat,
        chat.lastAnswer(), true);
    final String text = prompt.rendered().text();
    chats.exchanges().prepare(turn, input.branch(), input.commit(), ENGINE, text,
        prompt.guidance());
    final Optional<UUID> session = status == Status.COMPLETED
        ? Optional.of(thread) : Optional.empty();
    if (session.isPresent()) {
      chats.exchanges().record(turn, new HarnessResult("{\"answer\":\"OK\"}", Optional.of(ENGINE),
          Optional.empty(), session));
    }
    chats.exchanges().finish(turn, status, session, Optional.empty());
    return text;
  }
}

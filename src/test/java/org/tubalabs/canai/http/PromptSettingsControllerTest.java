package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview;
import org.tubalabs.canai.integration.ai.prompts.template.PromptReview.Choice;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class PromptSettingsControllerTest {
  @MockitoBean
  org.tubalabs.canai.integration.git.GitCheckout git;

  private static final String APP = "/settings/prompts";
  private static final String BOARD = "/r/team/settings/prompts";
  private static final PromptType TYPE = PromptType.TICKET_REWRITE;
  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;

  @DynamicPropertySource
  static void settings(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @Test
  void editsWithoutAWarningAndReviewsAppAndBoardUpgrades(@Autowired MockMvc mvc,
      @Autowired AppPromptService app, @Autowired BoardBaseService boards,
      @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path checkout = Files.createDirectories(runtime.resolve("boards/team/checkout"));
    Files.createDirectories(checkout.resolveSibling("board"));
    Files.writeString(checkout.getParent().resolve("settings.yml"), """
        id: team
        name: Team
        gitPath: fixture
        """);
    for (final String path : List.of(APP, BOARD)) {
      mvc.perform(get(path).param("type", "INVESTIGATION_TO_TICKETS"))
          .andExpect(status().isOk())
          .andExpect(content().string(containsString("ticket-drafts-v1")))
          .andExpect(content().string(containsString("tickets array of the final reply")))
          .andExpect(content().string(not(containsString("stage_ticket_drafts"))));
      mvc.perform(get(path).param("type", "MICRO_IMPLEMENTATION"))
          .andExpect(status().isBadRequest());
    }
    final MvcResult appPage = mvc.perform(get(APP)).andExpect(status().isOk()).andReturn();
    mvc.perform(submit(APP, appPage, Choice.SAVE).param("text", "Draft ${missingVariable}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"text\"")))
        .andExpect(content().string(containsString("Draft ${missingVariable}")));
    mvc.perform(submit(APP, appPage, Choice.SAVE).param("text", "App wording"))
        .andExpect(redirectedUrl(APP + "?type=" + TYPE));
    final MvcResult boardPage = mvc.perform(get(BOARD)).andExpect(status().isOk())
        .andExpect(content().string(containsString("rewrite-v2")))
        .andExpect(content().string(containsString("value=\"${fullTicket}\"")))
        .andExpect(content().string(containsString("value=\"${categoryInstructions}\"")))
        .andExpect(content().string(containsString("Optional Markdown guidance")))
        .andExpect(content().string(containsString("App wording"))).andReturn();
    mvc.perform(submit(BOARD, boardPage, Choice.SAVE).param("text", "Board wording"))
        .andExpect(redirectedUrl(BOARD + "?type=" + TYPE));
    mvc.perform(get("/r/team/")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Review app prompt updates"))))
        .andExpect(content().string(not(containsString("Review board prompt updates"))));

    final String previous = "Previous bundled wording";
    Files.writeString(runtime.resolve("prompts/.baselines/ticket-rewrite.md"), previous);
    final Path data = checkout.resolveSibling("board");
    Files.writeString(data.resolve(".canai/prompts/.baselines/ticket-rewrite.md"), previous);
    final BoardBaseDbo team = boards.find("team").orElseThrow();
    settings.confirmConfiguration(team, settings.configuration(team).review().revision(), true);
    final String boardHtml = mvc.perform(get("/r/team/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(boardHtml).containsSubsequence("id=\"board-overview\"", "Review app prompt updates",
        "Review board prompt updates", "board-toolbar", "href=\"/r/team/knowledge\"");
    final MvcResult boardUpdate = mvc.perform(get(BOARD)).andExpect(status().isOk())
        .andExpect(content().string(containsString(previous)))
        .andExpect(content().string(containsString("Board wording")))
        .andExpect(content().string(containsString("Keep my override")))
        .andExpect(content().string(containsString("Use latest bundled prompt")))
        .andExpect(content().string(containsString("Save revised override"))).andReturn();
    mvc.perform(submit(BOARD, boardUpdate, Choice.SAVE).param("text", "My ${invalid} draft"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("rewrite-v2")))
        .andExpect(content().string(containsString("value=\"${ticket.priority}\"")))
        .andExpect(content().string(containsString("My ${invalid} draft")));
    final String revised = "Revised board wording\n${categoryInstructions}";
    mvc.perform(submit(BOARD, boardUpdate, Choice.SAVE).param("text", revised))
        .andExpect(status().is3xxRedirection());
    mvc.perform(submit(BOARD, boardUpdate, Choice.USE_BUNDLED)).andExpect(status().isConflict());
    mvc.perform(get("/r/team/")).andExpect(content().string(
        not(containsString("Review board prompt updates"))));
    assertThat(data.resolve(".canai/prompts/ticket-rewrite.md"))
        .hasContent(revised);

    final MvcResult appUpdate = mvc.perform(get(APP)).andExpect(status().isOk()).andReturn();
    mvc.perform(submit(APP, appUpdate, Choice.KEEP)).andExpect(status().is3xxRedirection());
    assertThat(app.get(TYPE).text()).isEqualTo("App wording");
    mvc.perform(get("/settings")).andExpect(content().string(
        not(containsString("Review app prompt updates"))));
    final MvcResult kept = mvc.perform(get(APP)).andExpect(status().isOk()).andReturn();
    mvc.perform(submit(APP, kept, Choice.USE_BUNDLED)).andExpect(status().is3xxRedirection());
    assertThat(app.get(TYPE).origin()).isEqualTo(Origin.BUNDLED);
  }

  @Test
  void permissionsFollowTheCatalogAndExecutionContracts(@Autowired MockMvc mvc,
      @Autowired PromptCatalog catalog) throws Exception {
    for (final PromptType type : catalog.operations()) {
      final String page = page(mvc, "/settings/permissions", type);
      assertThat(page).contains("href=\"/settings/prompts?type=" + type + "\"",
          "selected=\"selected\">" + catalog.definition(type).filename())
          .doesNotContain("settingsToken", "method=\"post\"");
      if (List.of(PromptType.CANCEL, PromptType.CATEGORY_CHECK, PromptType.RELEASE_CANDIDATE)
          .contains(type)) {
        assertThat(page).contains("Execution unavailable")
            .doesNotContain("class=\"permission-source");
        continue;
      }
      assertThat(page).contains("class=\"permission-source\">Sandbox",
          "class=\"permission-source\">Canai");
      if (type == PromptType.INVESTIGATION) {
        assertThat(page).contains("Read-only by default", "Permitted inspections run without asking",
            "Allow once", "Decline", "remote users", "working directory", "fresh approval",
            "MCP actions", "launch processes");
      } else {
        assertThat(page).doesNotContain("One command or MCP action at a time");
      }
      assertThat(page.contains("Writable report directory")).as(type.name())
          .isEqualTo(type.operation().hasReportDirectory());
      assertThat(page.contains("class=\"permission-source\">Automatic review")).as(type.name())
          .isEqualTo(type.usesResourceLeases());
      assertThat(page.contains("Request a lease first")).as(type.name())
          .isEqualTo(catalog.instructions(type).contains("acquire_resource_lease"));
      assertThat(page.contains("Agent pushes to testing")).as(type.name())
          .isEqualTo(catalog.instructions(type).contains("Push the merge commit to testing"));
    }
  }

  @Test
  void permissionsKeepScopeAndNeverReviewOrExposeOverrides(@Autowired MockMvc mvc)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path registration = Files.createDirectories(runtime.resolve("boards/studio"));
    Files.createDirectories(registration.resolve("board"));
    final Path prompts = Files.createDirectories(registration.resolve("checkout/.canai/prompts"));
    Files.writeString(registration.resolve("settings.yml"), """
        id: studio
        name: Studio
        gitPath: confidential-repository
        """);
    final Path local = registration.resolve("yolo-settings.yml");
    final String policy = """
        repository: confidential-repository
        enabled: true
        planningRequired: false
        """;
    Files.writeString(local, policy);
    final Path override = prompts.resolve("design.md");
    Files.writeString(override, "Private template");
    final String board = "/r/studio/settings";
    final String guide = page(mvc, board + "/permissions", PromptType.YOLO_EXECUTE);
    assertThat(guide).contains("Studio settings", "href=\"/r/studio/\"",
        "data-active-tab=\"permissions\"", "data-settings-panel=\"permissions\"",
        "Enabled · Planning off", "href=\"#yolo-title\"", "id=\"yolo-title\"",
        "action=\"/r/studio/settings/permissions/yolo\"", "name=\"settingsToken\"",
        "Anyone with board access", "server account", "restart the server", "canai-logs branch")
        .doesNotContain("client certificate", "confidential-repository", "Private template",
            runtime.toString());
    final String save = "Save YOLO settings";
    assertThat(guide.split(save, -1)).hasSize(3);
    assertThat(guide).containsSubsequence("name=\"settingsToken\"", save, "id=\"yolo-enabled\"",
            "id=\"yolo-planning\"", save, "</form>")
        .containsOnlyOnce("name=\"settingsToken\"");
    assertThat(page(mvc, board + "/permissions", PromptType.DESIGN))
        .contains("outside the repository", "id=\"yolo-enabled\"", "id=\"yolo-planning\"")
        .doesNotContain("Private template");
    assertThat(page(mvc, "/settings/permissions", PromptType.YOLO_PLAN))
        .contains("href=\"/r/studio/settings/permissions#yolo-title\"")
        .doesNotContain("id=\"yolo-enabled\"", "id=\"yolo-planning\"", "Save YOLO settings");
    assertThat(page(mvc, board + "/permissions", PromptType.DREAMING))
        .contains("href=\"/r/studio/settings#dreaming\"");
    assertThat(local).hasContent(policy);
    assertThat(override).hasContent("Private template");
    assertThat(prompts.resolve(".baselines/design.md")).doesNotExist();
    for (final String path : List.of("/settings", board)) {
      assertThat(page(mvc, path + "/prompts", PromptType.IMPLEMENTATION_RESUME))
          .contains("Workspace write",
              "href=\"" + path + "/permissions?type=IMPLEMENTATION_RESUME\"");
      mvc.perform(get(path)).andExpect(status().isOk())
          .andExpect(content().string(containsString("href=\"" + path + "/permissions\"")));
    }
    mvc.perform(get("/settings/permissions").param("type", "MEMORY_CHOICE"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/r/unknown/settings/permissions")).andExpect(status().isNotFound());
  }

  private static String page(MockMvc mvc, String path, PromptType type) throws Exception {
    return mvc.perform(get(path).param("type", type.name())).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
  }

  @Test
  void showsHelpForTheOpenPrompt(@Autowired MockMvc mvc) throws Exception {
    mvc.perform(get(APP).param("type", "TICKET_CLASSIFICATION")).andExpect(status().isOk())
        .andExpect(content().string(containsString("classification-v1")))
        .andExpect(content().string(containsString("available category names")))
        .andExpect(content().string(containsString("value=\"${classificationScope}\"")))
        .andExpect(content().string(not(containsString("value=\"${fullTicket}\""))));
    mvc.perform(get(APP).param("type", "CATEGORY_CHECK")).andExpect(status().isOk())
        .andExpect(content().string(containsString("category-v1")))
        .andExpect(content().string(containsString("Placeholder help")))
        .andExpect(content().string(containsString("Example output")))
        .andExpect(content().string(containsString("value=\"${categoryText}\"")))
        .andExpect(content().string(containsString("data-example=\"User interface\"")))
        .andExpect(content().string(containsString("value=\"${allCategories}\"")))
        .andExpect(content().string(not(containsString("value=\"${ticket}\""))));
  }

  @Test
  void showsTheSelectedAnswerAndItsAlternativesAsReadOnlyJson(@Autowired MockMvc mvc,
      @Autowired PromptContracts contracts) throws Exception {
    final String body = mvc.perform(get(APP).param("type", "IMPLEMENTATION_RESUME"))
        .andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
    final String html = HtmlUtils.htmlUnescape(body);
    assertThat(html).contains("id=\"expected-answer\"");
    final int start = html.indexOf("id=\"expected-answer\"");
    final String section = html.substring(start, html.indexOf("</section>", start));
    final PromptContracts.Preview expected = contracts.preview(ReplyKind.IMPLEMENTATION);
    assertThat(section).contains(expected.version(), expected.schema(), "Other accepted answers")
        .contains(expected.examples().toArray(String[]::new))
        .contains("implemented", "needs_input", "failed")
        .doesNotContain("<textarea", "<input", "contenteditable");
  }

  @Test
  void commonInstructionsAreEditableWithoutAnAgentOrReply(@Autowired MockMvc mvc)
      throws Exception {
    final PromptType fragment = PromptType.COMMON_INSTRUCTIONS;
    final MvcResult page = mvc.perform(get(APP).param("type", fragment.name()))
        .andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .contains("common-instructions.md", "Shared fragment", "Save override",
            "value=\"${ticket.id}\"")
        .doesNotContain("View permissions", "Expected answer", "value=\"${commonInstructions}\"",
            "Show instructions sent before this template");
    mvc.perform(submit(APP, page, Choice.SAVE).param("text", "${commonInstructions}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("cannot include themselves")))
        .andExpect(content().string(containsString("aria-invalid=\"true\"")));
    assertThat(page(mvc, APP, PromptType.IMPLEMENTATION))
        .contains("value=\"${commonInstructions}\"", "/settings/prompts?type=COMMON_INSTRUCTIONS");
    mvc.perform(get("/settings/permissions").param("type", fragment.name()))
        .andExpect(status().isNotFound());
    assertThat(page(mvc, "/settings/permissions", PromptType.IMPLEMENTATION))
        .doesNotContain("common-instructions.md");
  }

  @Test
  void requiresTheSessionAndRegisteredPrompt(@Autowired MockMvc mvc) throws Exception {
    mvc.perform(post(APP).param("type", TYPE.name()).param("choice", "KEEP").param("revision", "x"))
        .andExpect(status().isForbidden());
    mvc.perform(get(APP).param("type", "ADVICE")).andExpect(status().isOk())
        .andExpect(content().string(containsString("investigation-v1")))
        .andExpect(content().string(containsString("value=\"${blocker}\"")));
    mvc.perform(get(APP).param("type", "MEMORY_CHOICE")).andExpect(status().isNotFound());
    mvc.perform(get("/r/unknown/settings/prompts")).andExpect(status().isNotFound());
  }

  @Test
  void fragmentsHaveRecoveryAndScopedPreviews(@Autowired MockMvc mvc,
      @Autowired AppPromptService app, @Autowired PromptCatalog catalog) throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path registration = Files.createDirectories(runtime.resolve("boards/fragments"));
    Files.createDirectories(registration.resolve("board"));
    Files.createDirectories(registration.resolve("checkout"));
    Files.writeString(registration.resolve("settings.yml"), """
        id: fragments
        name: Fragments
        gitPath: fixture
        """);
    final String board = "/r/fragments/settings/prompts";
    for (final String path : List.of(APP, board)) {
      final String html = page(mvc, path, PromptType.BOARD_KNOWLEDGE);
      assertThat(html).containsSubsequence("Standalone prompts", "Shared fragments",
          "Board knowledge", "Knowledge suggestions");
      assertThat(html).contains("prevent Canai from working correctly", "Restore default",
          path + "?type=IMPLEMENTATION_RESUME", path + "?type=TEST_FEATURE")
          .doesNotContain("Expected answer", "View permissions");
    }
    final String key = PromptType.BOARD_KNOWLEDGE.name();
    final MvcResult original = mvc.perform(get(APP).param("type", key)).andReturn();
    mvc.perform(submit(APP, original, Choice.SAVE).param("text", "App knowledge marker"))
        .andExpect(status().is3xxRedirection());
    try {
      final MvcResult inherited = mvc.perform(get(board).param("type", key)).andReturn();
      mvc.perform(submit(board, inherited, Choice.SAVE).param("text", "Board knowledge marker"))
          .andExpect(status().is3xxRedirection());
      final MvcResult local = mvc.perform(get(board).param("type", key)).andReturn();
      final String draft = "Unsent ${boardKnowledge}";
      final MvcResult invalid = mvc.perform(submit(board, local, Choice.SAVE).param("text", draft))
          .andExpect(status().isBadRequest()).andReturn();
      assertThat(invalid.getResponse().getContentAsString()).contains(draft, "Restore default",
          "Board knowledge marker", "aria-invalid=\"true\"", "Use app fragment");
      assertThat(page(mvc, APP, PromptType.DESIGN)).contains("App knowledge marker")
          .doesNotContain("Board knowledge marker");
      assertThat(page(mvc, board, PromptType.IMPLEMENTATION_RESUME))
          .contains("Board knowledge marker").doesNotContain("App knowledge marker");
      mvc.perform(submit(board, invalid, Choice.USE_BUNDLED).param("text", "${bad}"))
          .andExpect(status().is3xxRedirection());
      final MvcResult restored = mvc.perform(get(board).param("type", key)).andReturn();
      assertThat(restored.getModelAndView().getModel().get("editorText"))
          .isEqualTo(catalog.bundled(PromptType.BOARD_KNOWLEDGE).text());
      mvc.perform(submit(board, restored, Choice.INHERIT)).andExpect(status().is3xxRedirection());
      assertThat(page(mvc, board, PromptType.DESIGN)).contains("App knowledge marker");
    } finally {
      app.reset(PromptType.BOARD_KNOWLEDGE);
    }
  }

  @Test
  void remoteAppEditsCannotChangeSharedYoloGuidance(@Autowired MockMvc mvc) throws Exception {
    final MvcResult editor = mvc.perform(get(APP).param("type", "COMMUNICATION")).andReturn();
    for (final Choice action : Choice.values()) {
      mvc.perform(submit(APP, editor, action).header("Forwarded", "host=example.org")
          .param("text", "Remote edit")).andExpect(status().isForbidden());
    }
  }

  private static MockHttpServletRequestBuilder submit(String path, MvcResult page, Choice choice) {
    final Map<String, Object> model = page.getModelAndView().getModel();
    final PromptReview review = (PromptReview) model.get("review");
    return post(path).session((MockHttpSession) page.getRequest().getSession(false))
        .param("settingsToken", (String) model.get("settingsToken"))
        .param("type", review.type().name())
        .param("revision", review.revision())
        .param("choice", choice.name());
  }
}

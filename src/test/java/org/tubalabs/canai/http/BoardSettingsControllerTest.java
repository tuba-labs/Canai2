package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.AgentUpgrade;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.settings.BotConnections;
import org.tubalabs.canai.app.notification.settings.NotificationFixture;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.notification.settings.NotificationSettings.View;
import org.tubalabs.canai.app.report.video.YouTubeSettings;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.appearance.BoardTheme;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.RunningPlacement;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsDbo;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsService;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.HarnessQuotaCache;
import org.tubalabs.canai.integration.ai.quota.QuotaAccount;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.GitInvestigation;
import org.tubalabs.canai.integration.git.GitMcpInstallation;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.HomepageResult;
import org.tubalabs.canai.integration.github.HomepageReview;
import org.tubalabs.canai.integration.github.WebsiteRepository;
import org.tubalabs.canai.integration.notification.BotVerification;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.integration.notification.matrix.MatrixDiscovery;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.trixnity.MatrixHomeserver;
import org.tubalabs.canai.integration.youtube.YouTubeApi;
import org.tubalabs.canai.tools.CanaiDirectory;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class BoardSettingsControllerTest {
  @MockitoBean
  org.tubalabs.canai.integration.git.GitCheckout git;

  private static final String APP_SAVE = "/settings/board-defaults";
  private static final String CODEX_SAVE = "/settings/codex";
  private static final String PRICING = "/settings/pricing";
  private static final String SUGGEST = PRICING + "/suggest";
  private static final String ASTRA = "gpt-6.2-astra";
  private static final String SUGGESTION = """
      {"harness":"codex","model":"gpt-6.2-astra","input":"9.01234567890123456789",
       "cached":"0.2","output":"42","source":"https://provider.example/pricing"}
      """;
  private static final String BOARD_SETTINGS = "/r/team/settings";
  private static final String MCP = BOARD_SETTINGS + "/mcp";

  @TempDir
  static Path runtime;

  @MockitoSpyBean
  AgentUpgrade upgrade;

  @Test
  void upgradeRequiresTheSettingsSessionAndReviewedOwner(@Autowired MockMvc mvc) throws Exception {
    final MockHttpSession session = new MockHttpSession();
    final UUID owner = UUID.randomUUID();
    final String url = "/settings/agent";
    final AgentUpgrade.Status outdated = new AgentUpgrade.Status("Agent outdated", "", true, false);
    doReturn(outdated).when(upgrade).status();
    mvc.perform(get("/settings").session(session))
        .andExpect(content().string(containsString("Agent outdated")))
        .andExpect(content().string(containsString("Upgrade agent")));
    mvc.perform(post(url).session(session).param("owner", owner.toString()))
        .andExpect(status().isForbidden());
    verify(upgrade, never()).request(any());
    doReturn(new AgentUpgrade.Status("Agent outdated", "Requested", false, true))
        .when(upgrade).request(owner);
    mvc.perform(post(url).session(session).param("owner", owner.toString())
        .param("settingsToken", FormToken.forSession(session)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.pending").value(true));
    verify(upgrade).request(owner);
  }

  @MockitoBean
  GitInvestigation source;

  @MockitoBean
  DreamEvidence evidence;

  @MockitoBean
  StartupChecks startup;

  @MockitoBean
  GitHubApp github;

  @MockitoBean
  WebsiteRepository website;

  @MockitoBean
  YouTubeApi youtube;

  @MockitoBean
  BotVerification verification;

  @MockitoSpyBean
  CodexHarness harness;

  @MockitoSpyBean
  MatrixLogin matrix;

  @MockitoSpyBean
  MatrixDiscovery discovery;

  @MockitoBean
  HarnessQuotaCache quotas;

  @MockitoBean
  GitMcpInstallation mcp;

  @MockitoSpyBean
  BoardTicketManager tickets;

  @DynamicPropertySource
  static void useTemporaryRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("canai.console-log-directory", () -> runtime.resolve("app & logs").toString());
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @Test
  void managesLocalTrustSeparatelyFromMcpInstallation(@Autowired MockMvc mvc) throws Exception {
    when(startup.ready()).thenReturn(true);
    registerBoard();
    final Path home = Files.createDirectories(runtime.resolve("codex-home"));
    final Path config = home.resolve("config.toml");
    final Path ticket = runtime.resolve("runs/team/CA-261225-ABC234");
    Files.createDirectories(ticket.resolve("workspace"));
    Files.createDirectories(ticket.resolve("feature"));
    Files.createDirectories(ticket.resolve("merge-" + "a".repeat(40)));
    Files.createDirectories(runtime.resolve("runs/other/CA-261225-DEF234/workspace"));
    final String path = BOARD_SETTINGS + "/codex-trust";
    final MvcResult page = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Board trust is off"))).andReturn();
    mvc.perform(post(path).param("grant", "true")).andExpect(status().isForbidden());
    mvc.perform(submit(page, path).param("grant", "true"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#codex-trust"));
    assertThat(Files.readString(config)).contains("checkout", "workspace", "feature", "merge-")
        .doesNotContain("DEF234", "other");
    mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Revoke board trust")));
    mvc.perform(submit(page, path).param("grant", "false"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#codex-trust"));
    assertThat(Files.readString(config)).doesNotContain("trust_level");
    Files.writeString(config, "token = 'fixture-secret");
    try {
      mvc.perform(submit(page, path).param("grant", "true"))
          .andExpect(flash().attribute("trustFailed", true));
      mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
          .andExpect(content().string(containsString("Check the local Codex config.toml")))
          .andExpect(content().string(not(containsString("fixture-secret"))));
    } finally {
      Files.delete(config);
    }
    verifyNoInteractions(mcp);
  }

  @Test
  void repositoryDetailSurvivesReloadWithoutChangingIndexing(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = registerBoard();
    final String path = BOARD_SETTINGS + "/context";
    final MvcResult initial = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(model().attribute("contextDetail", "MAXIMUM"))
        .andExpect(model().attribute("warningBytes", 96000))
        .andExpect(model().attribute("contextTokens", 192000))
        .andExpect(content().string(containsString("Maximum falls back to filenames."))).andReturn();
    final String html = initial.getResponse().getContentAsString();
    final int start = html.indexOf("action=\"" + path + "\"");
    assertThat(start).isNotNegative();
    final String form = html.substring(start, html.indexOf("</form>", start));
    final String save =
        "<button class=\"primary-action\" type=\"submit\">Save context settings</button>";
    assertThat(form.split("Save context settings", -1)).hasSize(3);
    assertThat(form)
        .containsSubsequence(save, "name=\"detail\"", "name=\"tokens\"", save, "Reset limit")
        .containsOnlyOnce("Reset limit");
    assertThat(html).containsOnlyOnce("Save warning threshold")
        .containsSubsequence("name=\"warningBytes\"", "Save warning threshold", "</form>");
    mvc.perform(submit(initial, path).param("detail", "FILES").param("tokens", "0"))
        .andExpect(status().isBadRequest()).andExpect(model().attribute("contextError", true));
    mvc.perform(submit(initial, path).param("detail", "FILES").param("tokens", "2000"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#codebase"));
    mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(model().attribute("contextDetail", "FILES"))
        .andExpect(model().attribute("contextTokens", 2000));
    mvc.perform(submit(initial, BOARD_SETTINGS + "/prompt-warning").param("warningBytes", "123"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#codebase"));
    assertThat(settings.context(board).tokens()).isEqualTo(2000);
    mvc.perform(submit(initial, path).param("detail", "FOLDERS").param("tokens", "2000")
        .param("reset", "true")).andExpect(redirectedUrl(BOARD_SETTINGS + "#codebase"));
    assertThat(settings.context(board).tokens()).isEqualTo(192000);
    assertThat(settings.context(board).warningBytes()).isEqualTo(123);
    assertThat(settings.codebaseEnabled(board)).isFalse();
    assertThat(settings.context(board.toBuilder().gitPath("other").build()).tokens())
        .isEqualTo(192000);
  }

  @Test
  void codebaseOptInIsLocalAndSurvivesReload(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = registerBoard();
    final String path = BOARD_SETTINGS + "/codebase";
    assertThat(settings.codebaseEnabled(board)).isFalse();
    final MvcResult initial = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Automatic indexing"))).andReturn();
    mvc.perform(post(path).param("enabled", "true")).andExpect(status().isForbidden());
    mvc.perform(submit(initial, path).param("enabled", "true"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#codebase"));
    assertThat(settings.codebaseEnabled(board)).isTrue();
    assertThat(settings.codebaseEnabled(board.toBuilder().gitPath("other").build())).isFalse();
    final MvcResult enabled = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Disable"))).andReturn();
    mvc.perform(submit(enabled, path).param("enabled", "false"))
        .andExpect(status().is3xxRedirection());
    assertThat(settings.codebaseEnabled(board)).isFalse();
  }

  @Test
  void savesEachNamedThemeAndRestoresTheSelection(@Autowired MockMvc mvc) throws Exception {
    when(startup.ready()).thenReturn(true);
    registerBoard();
    final MvcResult page = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString();
    assertThat(html).doesNotContain("canai-logs branch", "board-background",
        "themeBackground", "Use theme default");
    assertThat(html.split("name=\"theme\"", -1)).hasSize(11);
    for (final BoardTheme theme : BoardTheme.values()) {
      assertThat(html).contains(">" + theme.getLabel() + "<");
      mvc.perform(submit(page, BOARD_SETTINGS + "/appearance").param("theme", theme.name()))
          .andExpect(redirectedUrl(BOARD_SETTINGS + "#appearance"));
      mvc.perform(get("/r/team/")).andExpect(status().isOk())
          .andExpect(content().string(containsString("data-palette=\"" + theme + "\"")));
      final String saved = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk()).andReturn()
          .getResponse().getContentAsString();
      assertThat(saved).containsPattern("name=\"theme\"[^>]*value=\"" + theme + "\"[^>]*checked");
    }
  }

  @ParameterizedTest
  @CsvSource({"autoHideNeedsInput, NEEDS_INPUT, Needs input, RUNNING",
      "autoHideRunning, RUNNING, Running, NEEDS_INPUT"})
  void autoHideUpdatesAnOpenBoardAndCanBeCleared(String field, String stage, String label,
      String other, @Autowired MockMvc mvc) throws Exception {
    when(startup.ready()).thenReturn(true);
    registerBoard();
    final String save = BOARD_SETTINGS + "/appearance";
    final String checked = "name=\"" + field + "\"[^>]*checked";
    final String hidden = "<section(?=[^>]*data-stage=\"%s\")[^>]*\\bhidden\\b";
    final MvcResult page = mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .containsSubsequence("Board appearance", "name=\"" + field + "\"", "Save appearance")
        .doesNotContainPattern(checked);
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get("/r/team/").session(session))
        .andExpect(status().isOk()).andReturn();
    assertThat(initial.getResponse().getContentAsString()).contains(label + " (0)")
        .doesNotContainPattern(hidden.formatted(stage));
    mvc.perform(submit(page, save).param("theme", "HAPPY").param(field, "on"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#appearance"));
    assertThat(mvc.perform(get(BOARD_SETTINGS)).andReturn().getResponse().getContentAsString())
        .containsPattern(checked);
    final String header = "X-Canai-Board-Revision";
    final MvcResult updated = mvc.perform(get("/r/team/").session(session).header(header,
        initial.getModelAndView().getModel().get("boardRevision")))
        .andExpect(status().isOk()).andReturn();
    assertThat(updated.getResponse().getContentAsString())
        .containsPattern(hidden.formatted(stage)).doesNotContainPattern(hidden.formatted(other));
    final Object revision = updated.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get("/r/team/").session(session).header(header, revision))
        .andExpect(status().isNoContent());
    mvc.perform(submit(page, save).param("theme", "HAPPY"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#appearance"));
    final MvcResult restored = mvc.perform(get("/r/team/").session(session).header(header, revision))
        .andExpect(status().isOk()).andReturn();
    assertThat(restored.getResponse().getContentAsString()).contains(label + " (0)")
        .doesNotContainPattern(hidden.formatted(stage));
  }

  @Test
  void reviewsIncomingConfigurationAndRejectsStaleSaves(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardSettingsManager settings)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path root = Files.createDirectories(runtime.resolve("boards/studio"));
    Files.createDirectories(root.resolve("checkout"));
    Files.createDirectories(root.resolve("board/.canai"));
    Files.writeString(root.resolve("settings.yml"), "id: studio\nname: Studio\ngitPath: git\n");
    final BoardBaseDbo board = boards.find("studio").orElseThrow();
    final String path = "/r/studio/settings";
    final String confirm = path + "/configuration";
    final Path file = root.resolve("board/.canai/board-settings.yml");
    Files.writeString(file, "testingBranch: staging\nquickRegister: true\n");
    final MvcResult review = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accept reviewed configuration")))
        .andExpect(content().string(containsString("testingBranch: staging"))).andReturn();
    final String revision = settings.configuration(board).review().revision();
    assertThat(settings.loadBranches(board).testingBranch()).isEmpty();
    mvc.perform(post(confirm).param("revision", revision).param("accept", "true"))
        .andExpect(status().isForbidden());
    mvc.perform(submit(review, confirm).param("revision", revision).param("accept", "true"))
        .andExpect(redirectedUrl(path));
    assertThat(settings.loadBranches(board).testingBranch()).contains("staging");
    mvc.perform(submit(review, path).param("configurationRevision", revision)
        .param("testingBranch", "stale")).andExpect(status().isConflict());
    assertThat(settings.loadBranches(board).testingBranch()).contains("staging");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .build());
    final MvcResult notice = mvc.perform(get(path))
        .andExpect(content().string(containsString("Anyone with repository read access")))
        .andExpect(content().string(containsString("earlier revisions")))
        .andExpect(content().string(containsString("Acknowledge sharing notice"))).andReturn();
    mvc.perform(submit(notice, confirm).param("accept", "false")
        .param("revision", settings.configuration(board).review().revision()))
        .andExpect(redirectedUrl(path));
    assertThat(settings.configuration(board).disclosureRequired()).isFalse();
    assertThat(root.resolve("share-board-history.txt")).doesNotExist();
  }

  @Test
  void themeAndTabImageAreIndependentAndLocalToOneBoard(@Autowired MockMvc mvc) throws Exception {
    when(startup.ready()).thenReturn(true);
    registerBoard();
    final Path root = runtime.resolve("boards/atlas");
    Files.createDirectories(root.resolve("checkout"));
    Files.createDirectories(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), "id: atlas\nname: Atlas\ngitPath: git\n");
    final String path = "/r/atlas/settings";
    final String save = path + "/appearance";
    final MvcResult team = mvc.perform(get(BOARD_SETTINGS)).andReturn();
    mvc.perform(submit(team, BOARD_SETTINGS + "/appearance").param("theme", "HAPPY"))
        .andExpect(redirectedUrl(BOARD_SETTINGS + "#appearance"));
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession(false);
    final String token = (String) page.getModelAndView().getModel().get("settingsToken");
    mvc.perform(post(save)).andExpect(status().isForbidden());
    final BufferedImage image = new BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 48; x++) {
      for (int y = 0; y < 48; y++) {
        image.setRGB(x, y, x + y < 48 ? 0x2164bf : 0x46cfc2);
      }
    }
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ImageIO.write(image, "png", bytes);
    mvc.perform(submit(page, save).param("theme", "HIGH_TIDE"))
        .andExpect(redirectedUrl(path + "#appearance"));
    mvc.perform(multipart(save).file("tabImage", bytes.toByteArray()).session(session)
            .param("settingsToken", token).param("theme", "HIGH_TIDE"))
        .andExpect(redirectedUrl(path + "#appearance"));
    final Path file = root.resolve("board/.canai/appearance.yml");
    final String original = Files.readString(file);
    mvc.perform(submit(page, save).param("theme", "UNSUPPORTED").param("removeImage", "on"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Choose a listed board theme.")))
        .andExpect(content().string(containsString("data-active-tab=\"appearance\"")));
    mvc.perform(multipart(save).file("tabImage", new byte[] {1, 2, 3}).session(session)
            .param("settingsToken", token).param("theme", "INCOGNITO"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-active-tab=\"appearance\"")));
    assertThat(Files.readString(file)).isEqualTo(original);
    final String board = mvc.perform(get("/r/atlas/")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(board).contains("data-palette=\"HIGH_TIDE\"", "rel=\"icon\" type=\"image/png\"")
        .containsOnlyOnce("href=\"data:image/png;base64,")
        .containsOnlyOnce("src=\"data:image/png;base64,");
    bytes.reset();
    ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png", bytes);
    mvc.perform(multipart(save).file("tabImage", bytes.toByteArray()).session(session)
            .param("settingsToken", token).param("theme", "HIGH_TIDE"))
        .andExpect(redirectedUrl(path + "#appearance"));
    final String replacement = Files.readString(file);
    assertThat(replacement).isNotEqualTo(original).contains("HIGH_TIDE");
    mvc.perform(submit(page, save).param("theme", "MYSTERIOUS"))
        .andExpect(redirectedUrl(path + "#appearance"));
    assertThat(Files.readString(file)).isEqualTo(replacement.replace("HIGH_TIDE", "MYSTERIOUS"));
    mvc.perform(get("/r/atlas/"))
        .andExpect(content().string(containsString("data-palette=\"MYSTERIOUS\"")))
        .andExpect(content().string(containsString("rel=\"icon\" type=\"image/png\"")));
    final String other = mvc.perform(get("/r/team/")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(other).contains("src=\"data:image/png;base64,",
        "rel=\"icon\" type=\"image/svg+xml\"", "data-palette=\"HAPPY\"");
    mvc.perform(submit(page, save).param("removeImage", "on").param("theme", "MYSTERIOUS"))
        .andExpect(redirectedUrl(path + "#appearance"));
    mvc.perform(get("/r/atlas/"))
        .andExpect(content().string(containsString("data-palette=\"MYSTERIOUS\"")))
        .andExpect(content().string(not(containsString("data:image/png;base64,"))));
  }

  @Test
  void codeHealthDisplaysCachedProgressAndChecksTheSubmittedVersionLive(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards) throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path root = runtime.resolve("boards/review");
    Files.createDirectories(root.resolve("checkout"));
    Files.createDirectories(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), "id: review\nname: Review\ngitPath: git\n");
    final BoardBaseDbo board = boards.find("review").orElseThrow();
    final String path = "/r/review/settings";
    final String run = path + "/health/run";
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("Task", "Details", TicketPriority.LOW, false,
        engine, engine);
    store.tickets().createTicket(draft);
    final String idle = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(idle).contains("type=\"submit\">Run Code health now</button>")
        .doesNotContain(">Open review</a>");

    final CodeHealthDbo state = CodeHealthDbo.builder().testing("a".repeat(40)).knowledge("v1")
        .checks(Set.of(HealthCheck.SQL)).allowance(2).consumed(1).total(3)
        .phase(CodeHealthDbo.Phase.REVIEW).window(Instant.now()).build();
    final TicketDbo review = store.tickets().createTicket(draft.toBuilder()
        .type(TicketType.CODE_HEALTH).health(Optional.of(state)).ready(true).build());
    final String link = "/r/review/tickets/" + review.id().value();
    clearInvocations(tickets);
    final String running = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    verify(tickets, never()).forBoard(any());
    verifyNoInteractions(mcp);
    assertThat(running).contains("href=\"" + link + "\"", state.progress())
        .doesNotContain(run);

    final CodeHealthDbo exhausted = state.toBuilder().consumed(2).completed(1).build()
        .pause(Instant.now());
    final TicketDbo paused = store.tickets().saveTicket(review.toBuilder().ready(false)
        .health(Optional.of(exhausted)).build());
    doReturn(store.display()).when(tickets).display(board);
    final TicketDbo newer = store.tickets().saveTicket(paused.toBuilder().text("Updated").build());
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String version = Long.toString(paused.version());
    final String html = page.getResponse().getContentAsString();
    assertThat(html).contains("href=\"" + link + "\"", exhausted.progress(),
        "action=\"" + run + "\"", "name=\"resume\" value=\"" + version + "\"",
        ">Continue review</button>").doesNotContain(">Run Code health now</button>");
    mvc.perform(submit(page, run).param("resume", version)).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Review changed. Reopen Code health.")));
    assertThat(store.tickets().find(review.id())).contains(newer);
  }

  @Test
  void dreamingIsLocalAndOffUntilExplicitlySaved(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = new BoardBaseDbo("night", "Night", "git", null);
    final Path root = runtime.resolve("boards/night");
    Files.createDirectories(root.resolve("checkout"));
    Files.createDirectories(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), "id: night\nname: Night\ngitPath: git\n");
    final String path = "/r/night/settings";
    final String save = path + "/dreaming";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains("02:00", "05:00",
        "Require manual approval", "Allow automatic deletion and category merges",
        "data-settings-panel=\"dreaming\"", "Run Dreaming now",
        "/r/night/settings/prompts?type=DREAMING");
    mvc.perform(get(path + "/prompts").param("type", "DREAMING")).andExpect(status().isOk())
        .andExpect(content().string(containsString("dreamEvidence")));
    final String health = path + "/health";
    final String html = page.getResponse().getContentAsString();
    assertSaveButtons(html, "action=\"" + save + "\"", "Save Dreaming settings");
    assertThat(html).containsSubsequence("Save Dreaming settings", "id=\"dream-enabled\"",
        "id=\"dream-delete\"", "Save Dreaming settings", "</form>", "id=\"health-run\"", "</form>");
    assertSaveButtons(html, "action=\"" + health + "\"", "Save Code health settings");
    assertThat(html).containsSubsequence("Save Code health settings", "id=\"health-enabled\"",
        "name=\"checks\"", "Save Code health settings");
    assertThat(html).contains("Run Code health now", "Power of Ten", "SQL and query quality",
        "Change history", "Security", "Investigation runs", "Continue review",
        "type=\"button\" data-select-checks=\"all\"", "type=\"button\" data-select-checks=\"none\"");
    assertThat(html.split("name=\"checks\"")).hasSize(62);
    mvc.perform(post(health + "/run")).andExpect(status().isForbidden());
    mvc.perform(submit(page, health).param("start", "22:00").param("end", "04:00")
        .param("budget", "2")).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"checks\"")))
        .andExpect(content().string(containsString("Select at least one Code health check.")))
        .andExpect(content().string(containsString("data-active-tab=\"dreaming\"")));
    mvc.perform(submit(page, health).param("start", "22:00").param("end", "04:00")
        .param("budget", "2").param("enabled", "true").param("checks", "SQL", "AUTH"))
        .andExpect(redirectedUrl(path + "#dreaming"));
    assertThat(settings.health(board).checks()).extracting(Enum::name)
        .containsExactlyInAnyOrder("SQL", "AUTH");
    assertThat(settings.health(board).budget()).isEqualTo(2);
    assertThat(settings.health(board.toBuilder().gitPath("other").build()).enabled()).isFalse();
    final String run = "/r/night/dreams/run";
    mvc.perform(post(run)).andExpect(status().isForbidden());
    assertThat(settings.dreaming(board).autoApprove()).isFalse();
    assertThat(settings.dreaming(board).enabled()).isFalse();
    mvc.perform(post(save).param("start", "23:00").param("end", "04:15"))
        .andExpect(status().isForbidden());
    mvc.perform(submit(page, save).param("start", "02:00").param("end", "02:00"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"end\"")))
        .andExpect(content().string(containsString("data-active-tab=\"dreaming\"")));
    mvc.perform(submit(page, save).param("start", "23:00").param("end", "04:15")
        .param("enabled", "true").param("approvalChoices", "true").param("manualProducts", "true"))
        .andExpect(redirectedUrl(path + "#dreaming"));
    mvc.perform(submit(page, path).param("testingBranch", "test")).andExpect(redirectedUrl(path));
    assertThat(settings.dreaming(board).autoApprove()).isTrue();
    assertThat(settings.dreaming(board).start()).isEqualTo("23:00");
    assertThat(settings.dreaming(board.toBuilder().gitPath("different").build()).enabled())
        .isFalse();
    mvc.perform(get("/r/night/dreams")).andExpect(redirectedUrl("/r/night/knowledge/proposals"));
    assertThat(html).contains("Scheduled jobs", "Changes only", "name=\"allCategories\"",
        "type=\"date\"", "name=\"jobs\"")
        .doesNotContain("class=\"dream-history\"", "data-rewrite");
    mvc.perform(submit(page, save).param("start", "22:00").param("end", "03:00")
        .param("enabled", "true").param("scheduleChoices", "true")
        .param("scheduledJobs", "DISCOVER", "ORGANIZE")
        .param("approvalChoices", "true").param("manualLessons", "true")
        .param("deletions", "true")).andExpect(redirectedUrl(path + "#dreaming"));
    final DreamSettingsDbo saved = settings.dreaming(board);
    assertThat(saved.jobs().discover()).isTrue();
    assertThat(saved.jobs().cleanUp()).isFalse();
    assertThat(saved.jobs().organize()).isTrue();
    assertThat(saved.jobs().changesOnly()).isFalse();
    assertThat(saved.approval().lessons()).isFalse();
    assertThat(saved.approval().products()).isTrue();
    assertThat(saved.approval().deletions()).isTrue();
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("22:00")));
    mvc.perform(submit(page, run).param("range", "DATE").param("jobs", "DISCOVER")
        .param("allCategories", "on")).andExpect(redirectedUrl(path + "#dreaming"))
        .andExpect(flash().attribute("runField", "since"));
    settings.saveDreaming(board, false, "02:00", "05:00", false);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).suggestedInvestigationEngine(
            Optional.of(new EngineChoice("codex", null, null))).build());
    doReturn(true).when(harness).enabled();
    when(source.refresh(any(), any(), eq("test"))).thenReturn("a".repeat(40));
    when(evidence.head(any())).thenReturn("b".repeat(40));
    mvc.perform(submit(page, run).param("jobs", "CLEAN_UP").param("range", "CHANGES")
        .param("allCategories", "on")).andExpect(redirectedUrl(path + "#dreaming"))
        .andExpect(flash().attributeExists("runNotice"));
    final String ticket = mvc.perform(submit(page, run).param("jobs", "DISCOVER", "ORGANIZE")
        .param("range", "ALL").param("allCategories", "on"))
        .andExpect(status().is3xxRedirection())
        .andReturn().getResponse().getRedirectedUrl();
    assertThat(ticket).startsWith("/r/night/tickets/CA-");
    mvc.perform(submit(page, run)).andExpect(redirectedUrl(ticket));
    mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Dreaming on demand")));
    assertThat(settings.dreaming(board).enabled()).isFalse();
  }

  @Test
  void savesLayoutFromAppearanceIndependentlyOfBoardDefaults(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("studio", "Studio", "git", null);
    final Path root = runtime.resolve("boards/studio");
    Files.createDirectories(root.resolve("checkout"));
    Files.createDirectories(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), "id: studio\nname: Studio\ngitPath: git\n");
    final String path = "/r/studio/settings";
    final BoardSettingsDbo original = BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).markReadyByDefault(true)
        .runningPlacement(Optional.of(RunningPlacement.FIRST_COLUMN)).build();
    settings.saveBoardSettings(board, original);
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString().replaceAll("\\s+", " ");
    final String panel = html.substring(html.indexOf("data-settings-panel=\"appearance\""),
        html.indexOf("data-settings-panel=\"jobs\""));
    assertThat(html.split("name=\"runningPlacement\"", -1))
        .hasSize(RunningPlacement.values().length + 1);
    assertThat(html).containsOnlyOnce("name=\"showWhip\"")
        .containsOnlyOnce("name=\"autoHideRunning\"")
        .containsOnlyOnce("name=\"autoHideNeedsInput\"").doesNotContain("Save board layout");
    assertSaveButtons(panel, "<form ", "Save appearance");
    assertThat(panel.split("type=\"submit\"", -1)).hasSize(3);
    assertThat(panel).containsOnlyOnce("<form ")
        .containsSubsequence("multipart/form-data", "Board appearance", "name=\"theme\"",
            "name=\"tabImage\"", "Board layout", "name=\"runningPlacement\"",
            "value=\"FIRST_COLUMN\"", "checked=\"checked\">First column</label>",
            "name=\"autoHideRunning\"",
            "name=\"autoHideNeedsInput\"", "name=\"showWhip\"",
            "Save appearance", "</form>");

    final String save = path + "/appearance";
    for (final String invalid : List.of("UNKNOWN", "")) {
      mvc.perform(submit(page, save).param("theme", "HAPPY").param("runningPlacement", invalid)
              .param("_showWhip", "on"))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("data-active-tab=\"appearance\"")))
          .andExpect(content().string(containsString("Choose a Running placement from the list.")));
    }
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession(false);
    final String token = (String) page.getModelAndView().getModel().get("settingsToken");
    mvc.perform(multipart(save).file("tabImage", new byte[] {1, 2, 3}).session(session)
            .param("settingsToken", token).param("theme", "HAPPY")
            .param("runningPlacement", "LAST_COLUMN").param("_showWhip", "on"))
        .andExpect(status().isBadRequest());
    assertThat(root.resolve("board/.canai/appearance.yml")).doesNotExist();
    assertThat(settings.boardOverrides(board)).isEqualTo(original);
    mvc.perform(multipart(save).session(session).param("settingsToken", token)
            .param("theme", "FIREFLY").param("autoHideNeedsInput", "on")
            .param("autoHideRunning", "on")
            .param("runningPlacement", "BOTTOM_SWIMLANE").param("_showWhip", "on"))
        .andExpect(redirectedUrl(path + "#appearance"));
    final String saved = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
    assertThat(saved).containsPattern("name=\"theme\"[^>]*value=\"FIREFLY\"[^>]*checked")
        .containsPattern("name=\"autoHideNeedsInput\"[^>]*checked")
        .containsPattern("name=\"autoHideRunning\"[^>]*checked")
        .containsPattern("value=\"BOTTOM_SWIMLANE\"[^>]*checked[^>]*>Bottom swimlane")
        .doesNotContainPattern("name=\"showWhip\"[^>]*checked");
    final BoardSettingsDbo updated = original.toBuilder().showWhip(false)
        .runningPlacement(Optional.of(RunningPlacement.BOTTOM_SWIMLANE)).build();
    assertThat(settings.boardOverrides(board)).isEqualTo(updated);
    mvc.perform(submit(page, path).param("section", "DEFAULTS").param("_markReadyByDefault", "on"))
        .andExpect(redirectedUrl(path + "#board-defaults"));
    mvc.perform(submit(page, path + "/appearance").param("theme", "HAPPY"))
        .andExpect(redirectedUrl(path + "#appearance"));
    assertThat(settings.boardOverrides(board))
        .isEqualTo(updated.toBuilder().markReadyByDefault(false).build());
  }

  @Test
  void workspacePreferenceIsBoardLocalAndIndependentOfWorkerLimits(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardSettingsDbo workers = settings.loadScheduling();
    for (final String id : List.of("poolone", "pooltwo")) {
      final Path root = runtime.resolve("boards").resolve(id);
      Files.createDirectories(root.resolve("checkout"));
      Files.createDirectories(root.resolve("board"));
      Files.writeString(root.resolve("settings.yml"), "id: " + id + "\nname: Pool\ngitPath: git\n");
    }
    final BoardBaseDbo first = new BoardBaseDbo("poolone", "Pool", "git", null);
    final BoardBaseDbo second = new BoardBaseDbo("pooltwo", "Pool", "git", null);
    settings.saveBoardSettings(second, BoardSettingsDbo.builder().quickRegister(true).build());
    final String path = "/r/poolone/settings";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final int maximum = BoardSettingsManager.MAX_PARALLELISM;
    final String html = page.getResponse().getContentAsString();
    assertSlider(html, "workspacePoolSize", 0, maximum);
    assertSlider(html, "reservedWorkers", 0, maximum);
    assertThat(html).containsSubsequence("Ticket scheduling", "Reserved ticket workers",
        "<output for=\"reservedWorkers\">0</output>", "One implementation at a time");
    assertThat(html).containsSubsequence("Testing branch", "Workspace pool size",
        "<output for=\"workspacePoolSize\">1</output>", "disk space", "Write parallelism");
    assertThat(html).contains("One implementation at a time", "name=\"singleImplementation\"")
        .doesNotContain("name=\"singleImplementation\" value=\"true\" checked");
    assertThat(settings.boardOverrides(first).idleWorkspaceLimit()).isOne();
    settings.saveBoardSettings(first, BoardSettingsDbo.builder()
        .workspacePoolSize(Optional.of(Integer.MAX_VALUE)).build());
    mvc.perform(get(path)).andExpect(content().string(containsString(
        "<output for=\"workspacePoolSize\">" + maximum + "</output>")));
    assertThat(settings.boardOverrides(first).idleWorkspaceLimit()).isEqualTo(Integer.MAX_VALUE);
    mvc.perform(submit(page, path).param("section", "GENERAL")
            .param("singleImplementation", "true")
            .param("reservedWorkers", "3")
            .param("workspacePoolSize", Integer.toString(maximum)))
        .andExpect(redirectedUrl(path));
    for (final String invalid : List.of("-1", "1.5", "abc", "2147483648",
        Integer.toString(maximum + 1))) {
      mvc.perform(submit(page, path).param("section", "GENERAL")
              .param("workspacePoolSize", invalid))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("Enter a whole number from 0 to " + maximum)));
      mvc.perform(submit(page, path).param("section", "GENERAL").param("reservedWorkers", invalid))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("id=\"reservedWorkers-error\"")));
    }
    mvc.perform(submit(page, path).param("section", "DEFAULTS").param("workspacePoolSize", "5")
            .param("reservedWorkers", "4"))
        .andExpect(redirectedUrl(path + "#board-defaults"));
    assertThat(settings.loadTicketDefaults(first).idleWorkspaceLimit()).isEqualTo(maximum);
    assertThat(settings.loadTicketDefaults(first).reservedWorkers()).isEqualTo(3);
    assertThat(settings.loadTicketDefaults(second).reservedWorkers()).isZero();
    assertThat(settings.loadTicketDefaults(first).singleImplementation()).isTrue();
    assertThat(settings.loadTicketDefaults(second).singleImplementation()).isFalse();
    mvc.perform(get(path)).andExpect(content().string(containsString(
        "name=\"singleImplementation\" value=\"true\" checked")));
    assertThat(settings.loadTicketDefaults(second).idleWorkspaceLimit()).isOne();
    mvc.perform(submit(page, path).param("section", "GENERAL").param("workspacePoolSize", "0")
            .param("reservedWorkers", "0"))
        .andExpect(redirectedUrl(path));
    assertThat(settings.boardOverrides(first).reservedWorkers()).isZero();
    assertThat(settings.boardOverrides(first).workspacePoolSize()).contains(0);
    assertThat(settings.boardOverrides(first).singleImplementation()).isFalse();
    mvc.perform(get(path)).andExpect(content().string(containsString(
        "<output for=\"workspacePoolSize\">0</output>")));
    assertThat(settings.loadScheduling()).isEqualTo(workers);
  }

  @Test
  void savesCacheIntervalsIndependently(@Autowired MockMvc mvc,
      @Autowired CanaiController controller,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("library", "Library", "git", null);
    final Path root = runtime.resolve("boards/library");
    Files.createDirectories(root.resolve("checkout"));
    Files.createDirectories(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), "id: library\nname: Library\ngitPath: git\n");
    final String path = "/r/library/settings";
    final String caching = path + "/caching";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .containsOnlyOnce("Save cache settings")
        .containsSubsequence("name=\"manualProblems\"", "Save cache settings", "Empty a cache")
        .contains("AI Rewrite uses one extra call", "none for an existing ticket");
    final String app = "/settings/caching";
    final List<String> fields = List.of("tickets", "knowledge", "lessons", "reviews", "skills",
        "investigations", "problems", "backgroundStatus");
    final String html = mvc.perform(get("/settings")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsSubsequence("href=\"#caching\"", "Entire ticket cache",
        "value=\"3600\"", "Product knowledge", "Lessons", "Skills", "Knowledge reviews",
        "Investigations", "Problems", "value=\"300\"", "Background status checks");
    assertThat(html).doesNotContain("data-empty-cache", "name=\"manualProblems\"");
    assertSaveButtons(html, "action=\"" + app + "\"", "Save cache intervals");
    for (final String key : fields) {
      assertThat(html).contains("name=\"" + key + "\"", "id=\"" + key + "-help\"");
      assertThat(page.getResponse().getContentAsString()).contains("href=\"/settings#caching\"")
          .doesNotContain("name=\"" + key + "\"");
    }
    mvc.perform(post(caching)).andExpect(status().isForbidden());
    mvc.perform(post(app)).andExpect(status().isForbidden());
    mvc.perform(submit(page, path).param("testingBranch", "test"))
        .andExpect(redirectedUrl(path));
    mvc.perform(submit(page, app).param("backgroundStatus", "12").param("tickets", "120")
            .param("lessons", "45").param("knowledge", "60").param("reviews", "1")
            .param("skills", "90").param("problems", "600").param("investigations", "75"))
        .andExpect(redirectedUrl("/settings#caching"));
    mvc.perform(submit(page, caching).param("manualProblems", "true").param("tickets", "1"))
        .andExpect(redirectedUrl(path + "#caching"));
    final CacheLifetimesDbo expected = new CacheLifetimesDbo(120, 60, 45, 90, 1, 75, 12, 600);
    assertThat(mvc.perform(get(path)).andReturn().getResponse().getContentAsString())
        .containsSubsequence("every 12 s", "every 12 s", "every 12 s", "name=\"manualProblems\"",
            "checked", "Manual checks only", "/r/library/problems#ticket-problems");
    assertThat(settings.boardOverrides(board).testingBranch()).contains("test");
    assertThat(settings.cacheLifetimes()).isEqualTo(expected);
    final String empty = caching + "/empty";
    mvc.perform(post(empty).param("cache", "tickets")).andExpect(status().isForbidden());
    mvc.perform(submit(page, empty).param("cache", "all")).andExpect(status().isBadRequest());
    for (final String key : fields) {
      assertThat(page.getResponse().getContentAsString())
          .contains("data-empty-cache=\"" + key + "\"");
      mvc.perform(submit(page, empty).param("cache", key).param("tickets", "0"))
          .andExpect(status().isNoContent());
    }
    assertThat(settings.manualProblems(board)).isTrue();
    mvc.perform(submit(page, path).param("testingBranch", "new"))
        .andExpect(redirectedUrl(path));
    mvc.perform(submit(page, path).param("section", "DEFAULTS").param("markReadyByDefault", "true"))
        .andExpect(redirectedUrl(path + "#board-defaults"));
    assertThat(settings.boardOverrides(board).testingBranch()).contains("new");
    assertThat(settings.boardOverrides(board).aiOnlyTesting()).isFalse();
    assertThat(settings.boardOverrides(board).editTicketDrafts()).isFalse();
    assertThat(settings.boardOverrides(board).quickRegister()).isFalse();
    mvc.perform(submit(page, path).param("section", "GENERAL").param("testingBranch", "next")
            .param("quickRegister", "true")
            .param("aiOnlyTesting", "true").param("editTicketDrafts", "true"))
        .andExpect(redirectedUrl(path));
    mvc.perform(submit(page, path).param("section", "DEFAULTS").param("markReadyByDefault", "true")
            .param("_aiTestsByDefault", "on"))
        .andExpect(redirectedUrl(path + "#board-defaults"));
    assertThat(settings.loadTicketDefaults(board).aiOnlyTesting()).isTrue();
    assertThat(settings.loadTicketDefaults(board).editTicketDrafts()).isTrue();
    assertThat(settings.loadTicketDefaults(board).quickRegister()).isTrue();
    assertThat(settings.loadTicketDefaults(board).aiTestsByDefault()).isFalse();
    assertThat(mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString()).contains(
            "name=\"quickRegister\" value=\"true\" checked",
            "name=\"editTicketDrafts\" value=\"true\" checked",
            "name=\"aiOnlyTesting\" value=\"true\" checked");
    assertThat(settings.boardOverrides(board).markReadyByDefault()).isTrue();
    mvc.perform(submit(page, path).param("section", "DEFAULTS").param("runningPlacement", "invalid"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-active-tab=\"board-defaults\"")))
        .andExpect(content().string(containsString("value=\"next\"")));
    final MockMvc binding = standaloneSetup(controller).build();
    for (final String invalid : List.of("0", "-1", "1.5", "9999999999", "abc", "1e2", "1 2")) {
      final MockHttpServletRequestBuilder request = submit(page, app);
      fields.forEach(field -> request.param(field, invalid));
      final MockMvc client = invalid.equals("1.5") ? mvc : binding;
      final MvcResult result = client.perform(request).andExpect(status().isBadRequest())
          .andExpect(model().attributeHasFieldErrors("cacheForm", fields.toArray(String[]::new)))
          .andReturn();
      if (client == mvc) {
        for (final String field : fields) {
          assertThat(result.getResponse().getContentAsString()).contains(
              field + "-help " + field + "-error", "data-active-tab=\"caching\"", "value=\"1.5\"");
        }
      }
    }
    assertThat(settings.cacheLifetimes()).isEqualTo(expected);
    mvc.perform(get("/settings")).andExpect(content().string(containsString("value=\"120\"")));
    final MockHttpServletRequestBuilder clear = submit(page, app);
    fields.forEach(field -> clear.param(field, ""));
    mvc.perform(clear).andExpect(redirectedUrl("/settings#caching"));
    assertThat(settings.cacheLifetimes()).isEqualTo(CacheLifetimesDbo.DEFAULTS);
    assertThat(settings.manualProblems(board)).isTrue();
    mvc.perform(submit(page, caching)).andExpect(redirectedUrl(path + "#caching"));
    assertThat(settings.manualProblems(board)).isFalse();
  }

  @Test
  void pausesTicketAdmissionIndependentlyOfBoardDefaults(@Autowired MockMvc mvc,
      @Autowired RestartAdmission admission) throws Exception {
    final String path = "/settings/work";
    final MvcResult page = mvc.perform(get("/settings")).andReturn();
    assertThat(page.getResponse().getContentAsString()).containsSubsequence(
        "Ticket processing</h2>", "Do not accept work", "Enable work again on start", "Reason",
        "Scheduling</h2>", "Write parallelism");
    mvc.perform(post(path).param("paused", "true")).andExpect(status().isForbidden());
    mvc.perform(submit(page, path).param("paused", "true").param("reason", "x".repeat(251)))
        .andExpect(status().isBadRequest());
    assertThat(admission.acceptingWork()).isTrue();
    try {
      try (final RestartAdmission.Permit worker = admission.worker().orElseThrow()) {
        mvc.perform(submit(page, path).param("paused", "true").param("reason", " <Test> "))
            .andExpect(redirectedUrl("/settings#board-defaults"));
        assertThat(admission.worker()).isEmpty();
        mvc.perform(get("/restart/status"))
            .andExpect(jsonPath("$.detail").value("Waiting for 1 running ticket to finish. <Test>"));
      }
      mvc.perform(get("/settings")).andExpect(content().string(containsString("Resume work")))
          .andExpect(content().string(containsString("&lt;Test&gt;")));
      mvc.perform(get("/restart/status")).andExpect(jsonPath("$.detail").value("<Test>"))
          .andExpect(jsonPath("$.status.resumesOnStart").value(false));
      mvc.perform(submit(page, path).param("paused", "true").param("enableOnStart", "on"))
          .andExpect(status().is3xxRedirection());
      mvc.perform(get("/restart/status"))
          .andExpect(jsonPath("$.detail").value("New tickets will start after restart."));
    } finally {
      mvc.perform(submit(page, path).param("paused", "false").param("enableOnStart", "on"))
          .andExpect(status().is3xxRedirection());
    }
    assertThat(admission.acceptingWork()).isTrue();
    mvc.perform(get("/restart/status")).andExpect(jsonPath("$.heading").value(""));
  }

  @Test
  void showsLauncherAndHarnessLogsInSeparateLocations(@Autowired MockMvc mvc) throws Exception {
    final String html = mvc.perform(get("/settings")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsSubsequence("id=\"runtime\"", "Canai logs",
        HtmlUtils.htmlEscape(runtime.resolve("app & logs").toString()), "app.log", "app-errors.log",
        "Harness run logs", HtmlUtils.htmlEscape(runtime.resolve("runs").toString()),
        "stdout.jsonl", "stderr.log").doesNotContain(">Console</span>");
  }

  @Test
  void appliesOnlySuccessfullySavedLeaseLimitsToQueuedRequests(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired ResourceLeaseManager leases)
      throws Exception {
    final BoardSettingsDbo original = settings.loadAppDefaults();
    final BoardSettingsDbo defaults = original.toBuilder()
        .writeParallelism(Optional.of(11)).readOnlyParallelism(Optional.of(50))
        .maxResourceLeases(Optional.of(1)).build();
    settings.saveAppSettings(defaults);
    final Instant expires = Instant.now().plusSeconds(60);
    final UUID exchange = UUID.randomUUID();
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
         final Run a = leases.open("a", UUID.randomUUID(), Duration.ofMinutes(1), expires);
         final Run b = leases.open("b", exchange, Duration.ofMinutes(1), expires)) {
      a.acquire().orElseThrow();
      final Future<Optional<UUID>> waiting = pool.submit(b::acquire);
      await().until(() -> leases.occupancy().waiting() == 1);
      assertThat(leases.positions("b")).containsKey(exchange);
      final MvcResult page = mvc.perform(get("/settings")).andReturn();
      mvc.perform(submit(page, APP_SAVE).param("maxResourceLeases", "3")
              .param("designEngine.harness", "missing"))
          .andExpect(status().isBadRequest());
      assertThat(waiting.isDone()).isFalse();
      settings.saveAppSettings(defaults.toBuilder().maxResourceLeases(Optional.of(2)).build());
      assertThat(waiting.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(settings.loadScheduling().writeParallelism()).contains(11);
      assertThat(settings.loadScheduling().readOnlyParallelism()).contains(50);
    } finally {
      settings.saveAppSettings(original);
    }
  }

  @Test
  void savesAppDefaultsAndBoardOverridesThroughTheSameEditor(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = registerBoard();
    final String checkoutPath = checkoutPathMarkup(runtime.resolve("boards/team/checkout"));
    final MvcResult appPage = mvc.perform(get("/settings"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("action=\"/settings/board-defaults\"")))
        .andExpect(content().string(containsString("Write parallelism")))
        .andExpect(content().string(containsString("Read-only parallelism")))
        .andExpect(content().string(containsString("Maximum resource leases")))
        .andExpect(content().string(containsString("Automatic test deployments")))
        .andExpect(content().string(containsString("name=\"deploymentMinutes\" value=\"10\"")))
        .andExpect(content().string(containsString("Categorization harness")))
        .andExpect(content().string(containsString("Design harness")))
        .andExpect(content().string(containsString("Investigation harness")))
        .andExpect(content().string(containsString("Investigation interview")))
        .andExpect(content().string(containsString("Higher effort can take longer and cost more")))
        .andExpect(content().string(containsString("Withdraw ticket harness")))
        .andExpect(content().string(not(containsString("Local repository path"))))
        .andExpect(content().string(not(containsString("Testing branch"))))
        .andExpect(content().string(containsString("Check Codex MCP configuration")))
        .andExpect(content().string(not(containsString("mcp-form"))))
        .andExpect(content().string(not(containsString("Install MCP configuration"))))
        .andExpect(content().string(not(containsString("runningPlacement"))))
        .andExpect(content().string(not(containsString("singleImplementation"))))
        .andExpect(content().string(not(containsString("name=\"reservedWorkers\""))))
        .andExpect(content().string(not(containsString("restartBehaviour"))))
        .andExpect(content().string(not(containsString("Ticket defaults"))))
        .andExpect(content().string(not(containsString("publishBlog"))))
        .andExpect(content().string(containsString("value=\"gpt-6.2-sol\"")))
        .andExpect(content().string(not(containsString("Set suggestion"))))
        .andReturn();
    assertSaveButtons(appPage.getResponse().getContentAsString(), "app");
    for (final String invalid : List.of("0", "-1", "1.5", "", "abc", "2147483648")) {
      mvc.perform(submit(appPage, APP_SAVE)
              .param("automaticDeployment", "true").param("deploymentMinutes", invalid))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(containsString(
              invalid.equals("0") || invalid.equals("-1") ? "at least one whole minute"
                  : "Enter a deployment interval in whole minutes")));
    }
    final MvcResult saved = mvc.perform(submit(appPage, APP_SAVE)
            .param("writeParallelism", "6")
            .param("reservedWorkers", "3")
            .param("readOnlyParallelism", "4")
            .param("maxResourceLeases", "2")
            .param("recoveryTimeoutSeconds", "200")
            .param("hookTimeoutSeconds", "40")
            .param("automaticDeployment", "true")
            .param("deploymentMinutes", "7")
            .param("designEngine.harness", "codex")
            .param("classificationEngine.harness", "codex")
            .param("classificationEngine.model", "app-classifier")
            .param("classificationEngine.effort", "LOW")
            .param("designEngine.model", "app-design")
            .param("designEngine.effort", "LOW")
            .param("implementationEngine.harness", "codex")
            .param("implementationEngine.effort", "HIGH")
            .param("investigationEngine.harness", "codex")
            .param("investigationEngine.model", "app-investigation")
            .param("investigationEngine.effort", "MEDIUM")
            .param("investigationInterviewEngine.configured", "true")
            .param("investigationInterviewEngine.harness", "codex")
            .param("investigationInterviewEngine.model", "app-interview")
            .param("investigationInterviewEngine.effort", "HIGH")
            .param("mergeEngine.harness", "codex")
            .param("mergeEngine.model", "app-merge")
            .param("withdrawTicketEngine.harness", "codex")
            .param("withdrawTicketEngine.model", "gpt-6.2-astra")
            .param("withdrawTicketEngine.effort", "HIGH"))
        .andExpect(redirectedUrl("/settings#board-defaults"))
        .andReturn();
    final BoardSettingsDbo defaults = BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(6))
        .readOnlyParallelism(Optional.of(4))
        .maxResourceLeases(Optional.of(2))
        .recoveryTimeoutSeconds(Optional.of(200))
        .hookTimeoutSeconds(Optional.of(40))
        .automaticDeployment(true).deploymentMinutes(Optional.of(7))
        .suggestedClassificationEngine(Optional.of(
            new EngineChoice("codex", new AIModel("app-classifier"), AIEffort.LOW)))
        .suggestedDesignEngine(Optional.of(
            new EngineChoice("codex", new AIModel("app-design"), AIEffort.LOW)))
        .suggestedImplementationEngine(Optional.of(new EngineChoice("codex", null, AIEffort.HIGH)))
        .suggestedInvestigationEngine(Optional.of(
            new EngineChoice("codex", new AIModel("app-investigation"), AIEffort.MEDIUM)))
        .suggestedInvestigationInterviewEngine(Optional.of(
            new EngineChoice("codex", new AIModel("app-interview"), AIEffort.HIGH)))
        .suggestedMergeEngine(Optional.of(
            new EngineChoice("codex", new AIModel("app-merge"), null)))
        .suggestedWithdrawTicketEngine(Optional.of(
            new EngineChoice("codex", new AIModel("gpt-6.2-astra"), AIEffort.HIGH)))
        .build();
    assertThat(settings.loadAppSettings()).contains(defaults);
    mvc.perform(get("/settings").flashAttrs(saved.getFlashMap()))
        .andExpect(content().string(containsString("Settings saved.")))
        .andExpect(content().string(containsString("value=\"app-interview\"")))
        .andExpect(content().string(containsString("<output for=\"writeParallelism\">6</output>")))
        .andExpect(content().string(
            containsString("<output for=\"readOnlyParallelism\">4</output>")))
        .andExpect(content().string(containsString("<output for=\"maxResourceLeases\">2</output>")))
        .andExpect(content().string(containsString("value=\"app-design\"")));

    final String toolbar = mvc.perform(get("/r/team/")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(toolbar).containsSubsequence("class=\"board-project-actions\"",
        "aria-label=\"Open in IntelliJ\"",
        "href=\"jetbrains://open/project?git_url=git%40example.test%3Ateam%2Fboard.git\"",
        "Select the testing branch in IntelliJ after opening the project.",
        "src=\"/intellij-idea.svg\"", "aria-label=\"Dashboard\"", "href=\"/r/team/dashboard\"",
        "href=\"/r/team/settings\"", ">Board settings</a>");
    final MvcResult boardPage = mvc.perform(get(BOARD_SETTINGS))
        .andExpect(content().string(not(containsString("Do not accept work"))))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Testing branch")))
        .andExpect(content().string(not(containsString("Deployment branch"))))
        .andExpect(content().string(containsString("name=\"runningPlacement\"")))
        .andExpect(content().string(containsString("name=\"showWhip\" value=\"true\" checked")))
        .andExpect(content().string(not(containsString("Restart behaviour"))))
        .andExpect(content().string(not(containsString("Drain all work"))))
        .andExpect(content().string(matchesPattern(
            "(?s).*value=\"SWIMLANE\"[^>]*name=\"runningPlacement\""
                + " checked=\"checked\">Top swimlane</label>.*")))
        .andExpect(content().string(containsString("value=\"BEFORE_NEEDS_INPUT\"")))
        .andExpect(content().string(containsString(">First column</label>")))
        .andExpect(content().string(containsString(
            "name=\"runningPlacement\">Before Needs input</label>")))
        .andExpect(content().string(containsString(">Last column</label>")))
        .andExpect(content().string(containsString("Ticket defaults")))
        .andExpect(content().string(containsString("Publishing &amp; notifications")))
        .andExpect(content().string(not(containsString("publishBlog"))))
        .andExpect(content().string(not(containsString("includeBlogDetails"))))
        .andExpect(content().string(containsString("name=\"maxFactCharacters\"")))
        .andExpect(content().string(containsString("placeholder=\"199\"")))
        .andExpect(content().string(containsString("Mark ready")))
        .andExpect(content().string(containsString("Skip design")))
        .andExpect(content().string(not(containsString("name=\"writeParallelism\""))))
        .andExpect(content().string(not(containsString("name=\"readOnlyParallelism\""))))
        .andExpect(content().string(not(containsString("name=\"maxResourceLeases\""))))
        .andExpect(content().string(not(containsString("name=\"hookTimeoutSeconds\""))))
        .andExpect(content().string(not(containsString("name=\"recoveryTimeoutSeconds\""))))
        .andExpect(content().string(
            containsString("App default · OpenAI Codex · app-design · low")))
        .andExpect(content().string(
            containsString("App default · OpenAI Codex · app-investigation · medium")))
        .andExpect(content().string(
            containsString("App default · OpenAI Codex · app-interview · high")))
        .andExpect(content().string(
            containsString("App default · OpenAI Codex · gpt-6.2-astra · high")))
        .andExpect(content().string(not(containsString("value=\"app-design\""))))
        .andReturn();
    final String boardHtml = boardPage.getResponse().getContentAsString();
    assertSaveButtons(boardHtml, "general");
    assertSaveButtons(boardHtml, "board-defaults");
    assertThat(boardHtml)
        .containsSubsequence("Local repository path", checkoutPath, ">Git branches</h2>",
            "Testing branch", "Codex MCP", "form=\"mcp-form\"", "Install MCP configuration",
            "Save settings", "</form>", "id=\"mcp-form\"", "action=\"" + MCP + "/install\"");
    assertThat(settings.loadActualSettings(board)).isEmpty();

    mvc.perform(submit(boardPage, BOARD_SETTINGS)
            .param("testingBranch", "integration/team")
            .param("deploymentBranch", "release/team")
            .param("runningPlacement", "LAST_COLUMN")
            .param("_showWhip", "on")
            .param("restartBehaviour", "DRAIN_ALL")
            .param("maxFactCharacters", "321")
            .param("markReadyByDefault", "true")
            .param("skipDesignByDefault", "true")
            .param("_aiTestsByDefault", "on")
            .param("publishBlog", "true")
            .param("includeBlogDetails", "true")
            .param("writeParallelism", "3")
            .param("readOnlyParallelism", "8")
            .param("maxResourceLeases", "7")
            .param("recoveryTimeoutSeconds", "100")
            .param("designEngine.configured", "true")
            .param("classificationEngine.configured", "true")
            .param("classificationEngine.model", "board-classifier")
            .param("designEngine.effort", "EXTRA_HIGH")
            .param("investigationEngine.configured", "true")
            .param("investigationEngine.model", "board-investigation")
            .param("investigationEngine.effort", "LOW")
            .param("investigationInterviewEngine.configured", "true")
            .param("investigationInterviewEngine.harness", "codex")
            .param("investigationInterviewEngine.model", "board-interview")
            .param("mergeEngine.configured", "true")
            .param("mergeEngine.harness", "codex")
            .param("withdrawTicketEngine.configured", "true")
            .param("withdrawTicketEngine.model", "gpt-6.2-sol"))
        .andExpect(redirectedUrl(BOARD_SETTINGS));
    verifyNoInteractions(mcp);
    final EngineChoice withdrawal = new EngineChoice(new AIModel("gpt-6.2-sol"), null);
    final EngineChoice investigation = new EngineChoice(
        new AIModel("board-investigation"), AIEffort.LOW);
    final BoardSettingsDbo overrides = BoardSettingsDbo.builder()
        .testingBranch(Optional.of("integration/team"))
        .runningPlacement(Optional.of(RunningPlacement.LAST_COLUMN))
        .showWhip(false)
        .maxFactCharacters(Optional.of(321))
        .markReadyByDefault(true)
        .skipDesignByDefault(true)
        .aiTestsByDefault(false)
        .suggestedClassificationEngine(Optional.of(
            new EngineChoice(new AIModel("board-classifier"), null)))
        .suggestedDesignEngine(Optional.of(new EngineChoice(null, AIEffort.EXTRA_HIGH)))
        .suggestedInvestigationEngine(Optional.of(investigation))
        .suggestedInvestigationInterviewEngine(Optional.of(
            new EngineChoice("codex", new AIModel("board-interview"), null)))
        .suggestedMergeEngine(Optional.of(new EngineChoice("codex", null, null)))
        .suggestedWithdrawTicketEngine(Optional.of(withdrawal))
        .build();
    assertThat(settings.loadActualSettings(board)).contains(overrides);
    assertThat(settings.loadBranches(board)).isEqualTo(overrides.branches());
    mvc.perform(get("/r/team/")).andExpect(status().isOk())
        .andExpect(content().string(containsString(
            "title=\"Open in IntelliJ. Select the integration/team branch in IntelliJ after "
                + "opening the project.\"")));
    mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(
            "(?s).*value=\"LAST_COLUMN\"[^>]*name=\"runningPlacement\""
                + " checked=\"checked\">Last column</label>.*")))
        .andExpect(content().string(not(containsString("name=\"showWhip\" value=\"true\" checked"))))
        .andExpect(content().string(not(containsString("restartBehaviour"))))
        .andExpect(content().string(
            containsString("name=\"markReadyByDefault\" value=\"true\" checked")))
        .andExpect(content().string(
            containsString("name=\"skipDesignByDefault\" value=\"true\" checked")))
        .andExpect(content().string(not(
            containsString("name=\"aiTestsByDefault\" value=\"true\" checked"))))
        .andExpect(content().string(containsString("value=\"integration/team\"")))
        .andExpect(content().string(containsString("value=\"board-investigation\"")))
        .andExpect(content().string(containsString("value=\"board-interview\"")))
        .andExpect(content().string(not(containsString("value=\"release/team\""))));
    assertThat(settings.loadEffectiveSettings(board)).isEqualTo(overrides.toBuilder()
        .automaticDeployment(defaults.automaticDeployment())
        .deploymentMinutes(defaults.deploymentMinutes())
        .writeParallelism(defaults.writeParallelism())
        .readOnlyParallelism(defaults.readOnlyParallelism())
        .maxResourceLeases(defaults.maxResourceLeases())
        .hookTimeoutSeconds(defaults.hookTimeoutSeconds())
        .recoveryTimeoutSeconds(defaults.recoveryTimeoutSeconds())
        .suggestedClassificationEngine(Optional.of(
            new EngineChoice("codex", new AIModel("board-classifier"), null)))
        .suggestedDesignEngine(Optional.of(new EngineChoice("codex", null, AIEffort.EXTRA_HIGH)))
        .suggestedImplementationEngine(defaults.suggestedImplementationEngine())
        .suggestedInvestigationEngine(Optional.of(
            investigation.toBuilder().harness("codex").build()))
        .suggestedWithdrawTicketEngine(Optional.of(
            withdrawal.toBuilder().harness("codex").build()))
        .build());

    mvc.perform(submit(boardPage, BOARD_SETTINGS).param("maxFactCharacters", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Maximum fact length must be at least one")));
    mvc.perform(submit(boardPage, BOARD_SETTINGS).param("maxFactCharacters", "1.5"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Enter a positive whole number.")));
    mvc.perform(submit(boardPage, BOARD_SETTINGS).param("runningPlacement", "UNKNOWN"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Choose a Running placement from the list.")));
    mvc.perform(submit(boardPage, BOARD_SETTINGS)
            .param("testingBranch", "invalid..branch").param("deploymentBranch", "release/team"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(checkoutPath)))
        .andExpect(content().string(containsString("data-error-for=\"testingBranch\"")))
        .andExpect(content().string(containsString("Testing branch must be a Git branch name.")));
    mvc.perform(submit(boardPage, BOARD_SETTINGS)
            .param("testingBranch", "canai-reports"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Testing branch must be a Git branch name.")));
    assertThat(settings.loadActualSettings(board)).contains(overrides);

    mvc.perform(submit(boardPage, BOARD_SETTINGS).param("runningPlacement", "BEFORE_NEEDS_INPUT"))
        .andExpect(redirectedUrl(BOARD_SETTINGS));
    mvc.perform(get(BOARD_SETTINGS)).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(
            "(?s).*value=\"BEFORE_NEEDS_INPUT\"[^>]*name=\"runningPlacement\""
                + " checked=\"checked\">Before Needs input</label>.*")));

    mvc.perform(submit(boardPage, BOARD_SETTINGS)
            .param("_markReadyByDefault", "on")
            .param("_skipDesignByDefault", "on")
            .param("aiTestsByDefault", "true")
            .param("_designEngine.configured", "on")
            .param("_investigationEngine.configured", "on")
            .param("_investigationInterviewEngine.configured", "on")
            .param("investigationInterviewEngine.model", "board-interview")
            .param("investigationEngine.model", "board-investigation")
            .param("designEngine.effort", "EXTRA_HIGH")
            .param("_mergeEngine.configured", "on")
            .param("_withdrawTicketEngine.configured", "on"))
        .andExpect(redirectedUrl(BOARD_SETTINGS));
    assertThat(settings.loadActualSettings(board)).contains(BoardSettingsDbo.builder().build());
    assertThat(settings.loadEffectiveSettings(board)).isEqualTo(defaults);
    assertThat(settings.loadAppSettings()).contains(defaults);
  }

  @Test
  void showsCustomCheckoutPathEvenWhenSettingsCannotBeRead(@Autowired MockMvc mvc)
      throws Exception {
    final Path checkout = Files.createDirectories(runtime.resolve("boards/custom/source"));
    Files.createDirectories(checkout.resolveSibling("board"));
    Files.writeString(checkout.getParent().resolve("settings.yml"), """
        id: custom
        name: Custom board
        gitPath: git@example.test:team/board.git
        localFolder: boards/custom/source
        """);
    final String page = "/r/custom/settings";
    final String checkoutPath = checkoutPathMarkup(checkout);
    mvc.perform(get(page)).andExpect(status().isOk())
        .andExpect(content().string(containsString(checkoutPath)));

    final Path settingsDirectory = Files.createDirectories(checkout.resolveSibling("board")
        .resolve(CanaiDirectory.NAME));
    Files.writeString(settingsDirectory.resolve("board-settings.yml"), "[]");
    mvc.perform(get(page)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Invalid board configuration.")))
        .andExpect(content().string(containsString(checkoutPath)));
  }

  @Test
  void reportsInvalidFieldsAndKeepsTheSavedDefaults(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final BoardSettingsDbo defaults = BoardSettingsDbo.builder()
        .writeParallelism(Optional.of(5))
        .build();
    Files.writeString(runtime.resolve("board-settings.yml"), "maxParallelism: 5\n");
    final MvcResult page = mvc.perform(get("/settings"))
        .andExpect(content().string(
            containsString("<output for=\"readOnlyParallelism\">5</output>")))
        .andExpect(content().string(containsString("<output for=\"maxResourceLeases\">1</output>")))
        .andReturn();
    final String html = page.getResponse().getContentAsString();
    assertSlider(html, "writeParallelism", 1, 50);
    assertSlider(html, "readOnlyParallelism", 1, 50);
    assertSlider(html, "maxResourceLeases", 1, 10);

    mvc.perform(submit(page, APP_SAVE).param("writeParallelism", "51"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"writeParallelism\"")))
        .andExpect(content().string(containsString("Write parallelism must be between 1 and 50.")));
    mvc.perform(submit(page, APP_SAVE).param("readOnlyParallelism", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(
            "Read-only parallelism must be between 1 and 50.")));
    mvc.perform(submit(page, APP_SAVE).param("maxResourceLeases", "11"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(
            "Maximum resource leases must be between 1 and 10.")));

    mvc.perform(submit(page, APP_SAVE)
            .param("writeParallelism", "2.5")
            .param("readOnlyParallelism", "2.5")
            .param("maxResourceLeases", "2.5")
            .param("designEngine.harness", "codex")
            .param("designEngine.model", "entered-model")
            .param("designEngine.effort", "invalid"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Enter a whole number from 1 to 50.")))
        .andExpect(content().string(containsString("Choose an effort from the list.")))
        .andExpect(content().string(containsString("value=\"entered-model\"")));
    assertThat(settings.loadAppSettings()).contains(defaults);
  }

  private static void assertSaveButtons(String html, String part) {
    assertSaveButtons(html, "id=\"settings-" + part + "\"", "Save settings");
  }

  private static void assertSaveButtons(String html, String marker, String label) {
    final int start = html.indexOf(marker);
    assertThat(start).as("settings editor %s", marker).isNotNegative();
    final String form = html.substring(start, html.indexOf("</form>", start));
    final String save = "<button class=\"primary-action\" type=\"submit\">" + label + "</button>";
    assertThat(form.split(label, -1)).hasSize(3);
    assertThat(form.indexOf(save)).isBetween(0, form.indexOf("<section"));
    assertThat(form.lastIndexOf(save)).isGreaterThan(form.lastIndexOf("</section>"));
  }

  private static void assertSlider(String html, String name, int minimum, int maximum) {
    assertThat(html).containsPattern("<input(?=[^>]*name=\"" + name + "\")"
        + "(?=[^>]*type=\"range\")(?=[^>]*step=\"1\")(?=[^>]*min=\"" + minimum + "\")"
        + "[^>]*max=\"" + maximum + "\"");
  }

  @Test
  void testShortcutAndLinkSharingAreIndependent(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings, @Autowired BoardHookSettings hooks)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = registerBoard();
    final BoardHookSettingsDbo original = hooks.load(board);
    try {
      checkShortcut(mvc, settings);
    } finally {
      hooks.save(board, original);
    }
  }

  private static void checkShortcut(MockMvc mvc, NotificationSettings settings) throws Exception {
    final String path = BOARD_SETTINGS + "/hooks";
    final String notifications = BOARD_SETTINGS + "/notifications";
    final String url = "https://test.example.org/app";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(submit(page, path).param("testUrl", "").param("showOpenTest", "true"))
        .andExpect(redirectedUrl(path));
    mvc.perform(get("/r/team/")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Open test"))));
    mvc.perform(submit(page, path).param("testUrl", "javascript:alert(1)"))
        .andExpect(status().isBadRequest()).andExpect(model().attribute("hookField", "testUrl"));
    final String initial = mvc.perform(get(notifications)).andReturn().getResponse()
        .getContentAsString();
    assertThat(initial).doesNotContain("Include Test URL");
    for (final TicketHook hook : TicketHook.values()) {
      assertThat(initial).contains("name=\"start-" + hook.name() + "\"");
    }
    mvc.perform(submit(page, path).param("testUrl", url).param("showDeployNow", "true")
            .param("showOpenTest", "true").param("deploymentCommand", "publish"))
        .andExpect(redirectedUrl(path));
    mvc.perform(get(path)).andExpect(model().attribute("testUrl", url))
        .andExpect(model().attribute("showOpenTest", true));
    final String toolbar = mvc.perform(get("/r/team/")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    final String deployButton = "aria-label=\"Deploy now\"";
    assertThat(toolbar).containsSubsequence(deployButton, "href=\"" + url + "\"", "Open test");
    mvc.perform(submit(page, path).param("testUrl", url).param("showOpenTest", "true")
            .param("deploymentCommand", "")).andExpect(redirectedUrl(path));
    final String external = mvc.perform(get("/r/team/")).andReturn().getResponse()
        .getContentAsString();
    assertThat(external).contains("Open test").doesNotContain(deployButton);
    final MvcResult editor = mvc.perform(get(notifications)).andExpect(status().isOk()).andReturn();
    final String form = editor.getResponse().getContentAsString();
    for (final Event event : Event.values()) {
      assertThat(form).contains("name=\"includeTestUrl-" + event.name() + "\"");
    }
    final UUID id = UUID.randomUUID();
    mvc.perform(submit(editor, notifications).param("destination", id.toString())
            .param("name", "Examples").param("provider", "Simulation").param("choice", "SAVE")
            .param("start-BEGIN_DESIGN", "on").param("includeTestUrl-PUBLICATION", "on"))
        .andExpect(redirectedUrl(notifications + "?edit=" + id));
    final NotificationSettings.Target target = settings.target("team", id).orElseThrow();
    try {
      assertThat(target.destination().events().starts()).containsExactly(Event.BEGIN_DESIGN);
      assertThat(target.destination().events().includeTestUrl()).containsExactly(Event.PUBLICATION);
      assertThat(target.destination().events().publication()).isFalse();
      mvc.perform(submit(page, path).param("testUrl", "").param("showOpenTest", "true"))
          .andExpect(redirectedUrl(path));
      mvc.perform(get(path)).andExpect(model().attribute("testUrl", ""));
      mvc.perform(get("/r/team/")).andExpect(status().isOk())
          .andExpect(content().string(not(containsString("Open test"))));
    } finally {
      settings.remove("team", id, target.revision());
    }
  }

  @Test
  void savesDeploymentModesAndKeepsTheHookOnInvalidInput(@Autowired MockMvc mvc,
      @Autowired BoardHookSettings hooks) throws Exception {
    final BoardBaseDbo board = registerBoard();
    final String path = BOARD_SETTINGS + "/hooks";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Application test deployments")))
        .andExpect(model().attribute("showDeployNow", true))
        .andExpect(content().string(containsString("With manual button"))).andReturn();
    assertSaveButtons(page.getResponse().getContentAsString(), "action=\"" + path + "\"",
        "Save deployments and hooks");
    mvc.perform(submit(page, path).param("deploymentCommand", "sh deploy.sh")
            .param("deploymentTimeout", "23")).andExpect(redirectedUrl(path));
    assertThat(hooks.load(board).deployment()).isEqualTo(
        new DeploymentSettingsDbo(Mode.OFF, 10, "02:00", 23, "sh deploy.sh"));
    final MvcResult saved = mvc.perform(get(path))
        .andExpect(model().attribute("showDeployNow", false)).andReturn();
    assertThat(saved.getResponse().getContentAsString()).containsPattern(
        "<textarea[^>]*name=\"deploymentCommand\"[^>]*>sh deploy\\.sh</textarea>");
    mvc.perform(submit(page, path).param("showDeployNow", "true")
            .param("deploymentCommand", "run ${ticket.id}")).andExpect(status().isBadRequest())
        .andExpect(model().attribute("showDeployNow", true))
        .andExpect(content().string(containsString("cannot use ticket placeholders")))
        .andExpect(content().string(containsString(">run ${ticket.id}</textarea>")));
    assertThat(hooks.load(board).hideDeployNow()).isTrue();
    mvc.perform(submit(page, path).param("showDeployNow", "true")
            .param("manualOnlyNew", "true").param("deploymentCommand", ""))
        .andExpect(status().isBadRequest())
        .andExpect(model().attribute("hookField", "deploymentCommand"));
    mvc.perform(submit(page, path).param("deploymentOnMerge", "true")
            .param("deploymentCommand", "")).andExpect(status().isBadRequest())
        .andExpect(model().attribute("hookField", "deploymentCommand"));
    mvc.perform(submit(page, path).param("deploymentOnMerge", "true")
            .param("deploymentOnCron", "true").param("deploymentCron", "2 2 * * *")
            .param("showDeployNow", "true").param("manualOnlyNew", "true")
            .param("deploymentCommand", "publish")
            .param("enabled-BEGIN_MANUAL_TEST", "true").param("command-BEGIN_MANUAL_TEST", "old"))
        .andExpect(redirectedUrl(path));
    mvc.perform(get(path)).andExpect(content().string(containsString("value=\"2 2 * * *\"")))
        .andExpect(model().attribute("showDeployNow", true));
    for (final String cron : List.of("", "invalid", "60 * * * *", "0 0 31 2 *")) {
      mvc.perform(submit(page, path).param("deploymentOnCron", "true")
              .param("deploymentCron", cron).param("cronOnlyNew", "true"))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("data-error-for=\"deploymentCron\"")))
          .andExpect(model().attribute("schedule",
              new DeploymentForm(false, true, cron, true, true, "23", "publish")));
    }
    assertThat(hooks.load(board).commands()).containsEntry(TicketHook.BEGIN_MANUAL_TEST,
        new Hook(true, "old"));
    assertThat(hooks.load(board).deployment()).isEqualTo(DeploymentSettingsDbo.OFF.toBuilder()
        .mode(Mode.CRON).onMerge(true).cron("2 2 * * *").cronAlways(true).manualOnlyNew(true)
        .timeoutMinutes(23).command("publish").build());
  }

  @Test
  void editsLocalStageHooksAndOffersOnlyConsolePlaceholders(
      @Autowired MockMvc mvc, @Autowired BoardHookSettings hooks) throws Exception {
    final BoardBaseDbo board = registerBoard();
    final String path = BOARD_SETTINGS + "/hooks";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Begin design")))
        .andExpect(content().string(containsString("Verify build repair")))
        .andExpect(content().string(containsString("Required for Repair build and resume")))
        .andExpect(content().string(not(containsString("Fix it for me"))))
        .andExpect(content().string(containsString("value=\"${ticket.id}\"")))
        .andExpect(content().string(not(containsString("value=\"${fullTicket}\""))))
        .andReturn();
    final String command = "\"C:\\Board tools\\start.bat\" ${ticket.id}";
    mvc.perform(submit(page, path).param("enabled-BEGIN_DESIGN", "true")
            .param("command-BEGIN_DESIGN", command)
            .param("command-END_DESIGN", "notify ${ticket.title}"))
        .andExpect(redirectedUrl(path));
    assertThat(hooks.load(board).commands()).containsEntry(TicketHook.BEGIN_DESIGN,
        new Hook(true, command)).containsEntry(TicketHook.END_DESIGN,
            new Hook(false, "notify ${ticket.title}"));
    mvc.perform(submit(page, path).param("enabled-BEGIN_DESIGN", "true")
            .param("command-BEGIN_DESIGN", "notify ${fullTicket}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"command-BEGIN_DESIGN\"")))
        .andExpect(content().string(containsString("single-value placeholders")));
    assertThat(hooks.load(board).commands()).containsEntry(TicketHook.BEGIN_DESIGN,
        new Hook(true, command));
  }

  @Test
  void rejectsMissingAndUnknownAppHarnesses(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final Optional<BoardSettingsDbo> previous = settings.loadAppSettings();
    final MvcResult page = mvc.perform(get("/settings")).andReturn();
    mvc.perform(submit(page, APP_SAVE)
            .param("designEngine.harness", "codex")
            .param("mergeEngine.harness", "codex"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(
            containsString("Choose a registered harness for implementation.")));
    mvc.perform(submit(page, APP_SAVE)
            .param("designEngine.harness", "codex")
            .param("implementationEngine.harness", "codex")
            .param("investigationEngine.harness", "unknown"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(
            containsString("Choose a registered harness for investigation.")));
    mvc.perform(submit(page, APP_SAVE)
            .param("designEngine.harness", "codex")
            .param("implementationEngine.harness", "codex")
            .param("investigationEngine.harness", "codex")
            .param("mergeEngine.harness", "unknown"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Choose a registered harness for revert.")));
    mvc.perform(submit(page, APP_SAVE)
            .param("designEngine.harness", "codex")
            .param("implementationEngine.harness", "codex")
            .param("investigationEngine.harness", "codex")
            .param("mergeEngine.harness", "codex"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(
            containsString("Choose a registered harness for ticket withdrawal.")));
    mvc.perform(submit(page, APP_SAVE)
            .param("designEngine.harness", "codex")
            .param("implementationEngine.harness", "codex")
            .param("investigationEngine.harness", "codex")
            .param("mergeEngine.harness", "codex")
            .param("withdrawTicketEngine.harness", "codex")
            .param("classificationEngine.harness", "unknown"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(
            containsString("Choose a registered harness for ticket categorization.")));
    assertThat(settings.loadAppSettings()).isEqualTo(previous);
  }

  @Test
  void savesExactIndependentPricesIncludingToolDefault(@Autowired MockMvc mvc,
      @Autowired ModelPricingService pricing, @Autowired CodexCliSettingsService cli)
      throws Exception {
    final Optional<CodexCliSettingsDbo> before = cli.loadCliSettings();
    final MvcResult page = mvc.perform(get("/settings"))
        .andExpect(content().string(containsString("Model pricing")))
        .andExpect(content().string(containsString("Suggest rates with AI")))
        .andExpect(content().string(containsString("data-input=\"8\""))).andReturn();
    final String model = "gpt-6.1-sol";
    final String rate = "2.1234567890123456789";
    mvc.perform(price(page, model, rate)).andExpect(status().isOk());
    mvc.perform(price(page, "", "0")).andExpect(status().isOk());
    mvc.perform(price(page, model, "-1")).andExpect(status().isBadRequest())
        .andExpect(header().string("X-Canai-Field", "input"));
    mvc.perform(price(page, model, "1e100")).andExpect(status().isBadRequest());
    mvc.perform(price(page, "unlisted", "1")).andExpect(status().isBadRequest())
        .andExpect(header().string("X-Canai-Field", "model"));
    mvc.perform(price(page, model, "1").session(new MockHttpSession()))
        .andExpect(status().isForbidden());
    final TokenCost saved = pricing.cost("codex", model).orElseThrow();
    assertThat(saved.costPerInputToken()).isEqualByComparingTo("0.0000021234567890123456789");
    assertThat(saved.costPerCachedToken()).isEqualByComparingTo("0.00000015");
    assertThat(saved.costPerOutputToken()).isEqualByComparingTo("0.000012");
    assertThat(pricing.cost("codex", "").orElseThrow().costPerInputToken()).isZero();
    assertThat(pricing.cost("codex", "unlisted")).isEmpty();
    assertThat(cli.loadCliSettings()).isEqualTo(before);
    mvc.perform(get("/settings")).andExpect(content().string(containsString(rate)));
    verify(harness, never()).start(any());
  }

  private static MockHttpServletRequestBuilder price(MvcResult page, String model, String input) {
    return submit(page, PRICING).param("harness", "codex").param("model", model)
        .param("input", input).param("cached", "0.15").param("output", "12");
  }

  @Test
  void streamsSourcedRatesWithoutSavingOrSendingIdentity(@Autowired MockMvc mvc,
      @Autowired ModelPricingService pricing) throws Exception {
    final MvcResult page = mvc.perform(get("/settings")).andReturn();
    final Optional<TokenCost> before = pricing.cost("codex", ASTRA);
    doReturn(true).when(harness).enabled();
    mvc.perform(post(SUGGEST).param("harness", "codex").param("model", ASTRA))
        .andExpect(status().isForbidden());
    mvc.perform(suggest(page)).andExpect(content().string(containsString("\"error\"")));
    verify(harness, never()).start(any());
    connected();
    doAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
      assertThat(request.prompt()).contains("ChatGPT Pro", ASTRA, "gpt-6-luna")
          .doesNotContain("private@example.com", "private ticket");
      request.progress().accept(new HarnessProgress(OptionalInt.of(30), "Checking prices"));
      return completed(SUGGESTION);
    }).when(harness).start(any());
    final String events = mvc.perform(suggest(page).param("title", "private ticket"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(events).containsSubsequence("Checking prices", "\"result\"",
        "9.01234567890123456789", "https://provider.example/pricing");
    assertThat(pricing.cost("codex", ASTRA)).isEqualTo(before);
  }

  @Test
  void rejectsUnsupportedInvalidAndTimedOutRates(@Autowired MockMvc mvc,
      @Autowired ModelPricingService pricing, @Autowired HarnessRunManager runs) throws Exception {
    final MvcResult page = mvc.perform(get("/settings")).andReturn();
    final Optional<TokenCost> before = pricing.cost("codex", ASTRA);
    connected();
    for (final String reply : List.of("bad json", "{\"unsupported\":true}",
        SUGGESTION.replace(ASTRA, "gpt-6-luna"), SUGGESTION.replace("0.2", "-1"),
        SUGGESTION.replace("https:", "javascript:"), SUGGESTION + "{}")) {
      doReturn(completed(reply)).when(harness).start(any());
      mvc.perform(suggest(page)).andExpect(content().string(containsString("\"error\"")));
    }
    final HarnessRun slow = mock(HarnessRun.class);
    final CompletableFuture<HarnessResult> stopped = new CompletableFuture<>();
    when(slow.completion()).thenReturn(stopped);
    doReturn(Duration.ofMillis(1)).when(harness).runTimeout();
    doReturn(slow).when(harness).start(any());
    mvc.perform(suggest(page)).andExpect(content().string(containsString("timed out")));
    verify(slow).cancel();
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> idle = threads.submit(runs::awaitCancellations);
      try {
        await().atMost(Duration.ofSeconds(3))
            .until(() -> stopped.getNumberOfDependents() >= 3 || idle.isDone());
        assertThat(idle.isDone()).isFalse();
      } finally {
        stopped.cancel(false);
      }
      idle.get(3, TimeUnit.SECONDS);
    }
    assertThat(pricing.cost("codex", ASTRA)).isEqualTo(before);
  }

  private void connected() {
    doReturn(true).when(harness).enabled();
    final QuotaAccount account = new QuotaAccount(Optional.of("ChatGPT Pro"),
        Optional.of("private@example.com"));
    when(quotas.remaining(harness)).thenReturn(List.of(
        new HarnessQuota.Percent("5h", BigDecimal.TEN, Optional.empty(), account)));
  }

  private static MockHttpServletRequestBuilder suggest(MvcResult page) {
    return submit(page, SUGGEST).param("harness", "codex").param("model", ASTRA);
  }

  private static HarnessRun completed(String reply) {
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(
        new HarnessResult(reply, Optional.empty(), Optional.empty())));
    return run;
  }

  @Test
  void appSettingsFilterCoversAllTabsAndKeepsTheValidationTab(@Autowired MockMvc mvc)
      throws Exception {
    final MvcResult page = mvc.perform(get("/settings")).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString();
    assertThat(html).containsSubsequence("for=\"settings-search\"", "id=\"settings-search\"",
        "id=\"clear-filter\"", "data-active-tab=\"board-defaults\"", "id=\"settings-results\"",
        "src=\"/settings-nav.js\"", "id=\"work-settings\"");
    final String harnesses = html.substring(html.indexOf("id=\"harnesses\""),
        html.indexOf("id=\"runtime\""));
    assertSaveButtons(harnesses, "id=\"model-pricing\"", "Save pricing");
    assertThat(harnesses).containsOnlyOnce("Save settings")
        .containsOnlyOnce("Save warning threshold").containsOnlyOnce("id=\"suggest-rates\"")
        .containsSubsequence("codexRunTimeoutSeconds", "Save settings", "appBytes",
            "Save warning threshold", "Save pricing", "pricing-harness", "suggest-rates",
            "Save pricing");
    final List<String> tabs = List.of("board-defaults", "caching", "harnesses", "runtime",
        "development-tools");
    for (final String tab : tabs) {
      assertThat(html).contains("data-tab=\"" + tab + "\"", "data-settings-panel=\"" + tab + "\"");
    }
    mvc.perform(submit(page, CODEX_SAVE).param("codexRunTimeoutSeconds", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-active-tab=\"harnesses\"")))
        .andExpect(content().string(containsString(
            "Codex run timeout must be at least one second.")))
        .andExpect(content().string(containsString("id=\"settings-search\"")));
  }

  @Test
  void savesAndClearsTheCodexExecutable(
      @Autowired MockMvc mvc, @Autowired CodexCliSettingsService settings) throws Exception {
    final String executable = runtime.resolve("custom codex").toString();
    final MvcResult page = mvc.perform(get("/settings")).andReturn();
    final MvcResult saved = mvc.perform(submit(page, CODEX_SAVE)
            .param("codexExecutable", executable))
        .andExpect(redirectedUrl("/settings#harnesses"))
        .andReturn();
    assertThat(settings.loadCliSettings()).contains(new CodexCliSettingsDbo(executable));
    mvc.perform(get("/settings").flashAttrs(saved.getFlashMap()))
        .andExpect(content().string(containsString("Codex settings saved.")))
        .andExpect(content().string(containsString("value=\"" + executable + "\"")));

    mvc.perform(submit(page, CODEX_SAVE).param("codexExecutable", ""))
        .andExpect(redirectedUrl("/settings#harnesses"));
    assertThat(settings.loadCliSettings()).contains(new CodexCliSettingsDbo(null));
  }

  @Test
  void reportsOnlyConfirmedMissingConfigurationAndKeepsTicketsAvailable(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired BoardReadiness readiness)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = registerBoard();
    final Optional<BoardSettingsDbo> previous = settings.loadActualSettings(board);
    final String problems = "/r/team/problems";
    final String missing = "Repository MCP configuration is missing";
    try {
      settings.saveBoardSettings(board, BoardSettingsDbo.builder()
          .testingBranch(Optional.of("catalog")).build());
      when(mcp.inspect(any())).thenReturn(new Result("a", State.MISSING, ""),
          Result.attention("", "Check repository access."), new Result("b", State.CURRENT, ""));
      for (int render = 0; render < 2; render++) {
        mvc.perform(get("/r/team/")).andExpect(status().isOk());
        mvc.perform(get(problems)).andExpect(status().isOk())
            .andExpect(content().string(containsString(missing)))
            .andExpect(content().string(containsString(BOARD_SETTINGS + "#codex-mcp")))
            .andExpect(content().string(not(containsString("Ticket starts paused"))));
      }
      assertThat(readiness.canAttempt(board, Instant.now())).isTrue();
      mvc.perform(get(MCP).param("cached", "true")).andExpect(jsonPath("$.result.state")
          .value("MISSING"));
      verify(mcp).inspect(any());
      mvc.perform(get(MCP)).andExpect(jsonPath("$.result.state").value("ATTENTION"));
      mvc.perform(get(problems))
          .andExpect(content().string(containsString("Check repository access.")))
          .andExpect(content().string(not(containsString(missing))));
      mvc.perform(get(MCP)).andExpect(jsonPath("$.result.state").value("CURRENT"));
      mvc.perform(get(problems)).andExpect(content().string(not(containsString("mcp-issue"))));
      verify(mcp, times(3)).inspect(any());
      verify(mcp, never()).install(any(), any(), any());
    } finally {
      if (previous.isPresent()) {
        settings.saveBoardSettings(board, previous.orElseThrow());
      } else {
        Files.deleteIfExists(runtime.resolve("boards/team/board/.canai/board-settings.yml"));
        settings.confirmConfiguration(board,
            settings.configuration(board).review().revision(), true);
      }
    }
  }

  @Test
  void inspectsSavedBranchesAndInstallsOnlyWithMatchingSubmission(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = registerBoard();
    final Optional<BoardSettingsDbo> previous = settings.loadActualSettings(board);
    try {
      settings.saveBoardSettings(board, BoardSettingsDbo.builder()
          .testingBranch(Optional.of("test")).build());
      final MvcResult page = mvc.perform(get(BOARD_SETTINGS))
          .andExpect(content().string(containsString("id=\"mcp-branch\">test</code>")))
          .andReturn();
      assertThat(page.getResponse().getContentAsString()).containsSubsequence(
          "id=\"mcp-status\"", "id=\"mcp-commit\" hidden", "Checked commit:",
          "id=\"mcp-revision\"", "id=\"mcp-missing\" hidden",
          "independently launched Codex sessions",
          "Canai-managed runs receive MCP access automatically",
          "This warning does not pause ticket processing", "id=\"mcp-result\"");
      final String revision = "a".repeat(40);
      for (final State state : State.values()) {
        when(mcp.inspect(any())).thenReturn(new Result(revision, state, ""));
        mvc.perform(get(MCP)).andExpect(status().isOk())
            .andExpect(jsonPath("$.testing").value("test"))
            .andExpect(jsonPath("$.deployment").doesNotExist())
            .andExpect(jsonPath("$.result.state").value(state.name()))
            .andExpect(jsonPath("$.result.revision").value(revision));
      }
      mvc.perform(submit(page, MCP + "/install").param("testing", "stale")
              .param("deployment", "deploy").param("revision", revision))
          .andExpect(jsonPath("$.result.state").value("ATTENTION"));
      verify(mcp, never()).install(any(), any(), any());
      when(mcp.install(any(), any(), any())).thenReturn(new Result(revision, State.CURRENT, ""));
      mvc.perform(submit(page, MCP + "/install").param("testing", "test")
              .param("deployment", "deploy").param("revision", revision))
          .andExpect(jsonPath("$.result.state").value("CURRENT"));
      verify(mcp).install(any(), eq(revision), any());
    } finally {
      if (previous.isPresent()) {
        settings.saveBoardSettings(board, previous.orElseThrow());
      } else {
        Files.deleteIfExists(runtime.resolve("boards/team/board/.canai/board-settings.yml"));
        settings.confirmConfiguration(board,
            settings.configuration(board).review().revision(), true);
      }
    }
  }

  @Test
  void discordValidatesMergedAccessAndNeverEchoesIt(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings) throws Exception {
    final String path = "/settings/notifications";
    final UUID id = UUID.randomUUID();
    final String channel = "987654321012345678";
    final String credential = "sensitive-bot-token";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains("Discord", "Channel ID",
        "Bot token", "Copy Channel ID");
    mvc.perform(submit(page, path).param("choice", "SAVE").param("destination", id.toString())
            .param("provider", "Discord").param("name", "Announcements")
            .param("address", "wrong-channel").param("credential", credential))
        .andExpect(status().isBadRequest()).andExpect(content().string(containsString("channel ID")))
        .andExpect(content().string(not(containsString(credential))))
        .andExpect(content().string(not(containsString("wrong-channel"))));
    mvc.perform(submit(page, path).param("choice", "SAVE").param("destination", id.toString())
            .param("provider", "Discord").param("name", "Announcements").param("address", channel))
        .andExpect(status().isBadRequest()).andExpect(content().string(containsString("bot token")));
    assertThat(settings.target("", id)).isEmpty();
    mvc.perform(submit(page, path).param("choice", "SAVE").param("destination", id.toString())
            .param("provider", "Discord").param("name", "Announcements")
            .param("address", channel).param("credential", credential))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    final UUID revision = settings.target("", id).orElseThrow().revision();
    mvc.perform(submit(page, path).param("choice", "SAVE").param("destination", id.toString())
            .param("revision", revision.toString()).param("provider", "Discord")
            .param("name", "Announcements").param("enabled", "on").param("publication", "on"))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    assertThat(settings.target("", id).orElseThrow().access().credential()).isEqualTo(credential);
    final String html = mvc.perform(get(path).param("edit", id.toString()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Announcements", "Send test").doesNotContain(channel, credential);
    settings.remove("", id, settings.target("", id).orElseThrow().revision());
  }

  @Test
  void savesPublishingSeparatelyFromDestinationsAndGeneralSettings(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired NotificationSettings notifications)
      throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("blog", "Blog",
        "https://github.com/team/blog.git", null);
    final Path home = Files.createDirectories(runtime.resolve("boards/blog"));
    Files.createDirectory(home.resolve("checkout"));
    Files.createDirectory(home.resolve("board"));
    Files.writeString(home.resolve("settings.yml"), """
        id: blog
        name: Blog
        gitPath: https://github.com/team/blog.git
        """);
    final String general = "/r/blog/settings";
    final String path = general + "/notifications";
    final String publishing = path + "/publishing";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String save = "<button class=\"primary-action\" type=\"submit\">"
        + "Save publishing settings</button>";
    assertThat(page.getResponse().getContentAsString()).containsSubsequence(
        "<h1>Blog settings</h1>", "data-active-tab=\"notifications\"", "Development blog", publishing,
        save, "Publish on GitHub Pages", "Include ticket details and timing in blog posts",
        "Manage video uploads", "id=\"otherUrl\"", save, "</form>", "id=\"homepage\"",
        "Notification destinations", "Save destination")
        .containsOnlyOnce("id=\"publishing-status\"");
    assertThat(page.getResponse().getContentAsString()).contains("Create default homepage",
        "canai-blog", "gh-pages", "GitHub Actions", "publicUrl", "homepage.zip",
        "Workflows write access", "website/index.html", "Replace default homepage",
        "Overwrite and push", "entire live GitHub Pages site", "Requires integrated publishing")
        .containsPattern("id=\"homepage-review\"[^>]*disabled");
    mvc.perform(post(path + "/homepage/review")).andExpect(status().isForbidden());
    mvc.perform(submit(page, path + "/homepage/replace")).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Confirmation expired")));
    mvc.perform(submit(page, path + "/homepage")).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Enable integrated publishing")));
    mvc.perform(get(path + "/homepage.zip")).andExpect(status().isOk())
        .andExpect(content().contentType("application/zip"));
    final UUID id = UUID.randomUUID();
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "News").param("provider", "Simulation").param("withdrawal", "on")
            .param("publishBlog", "true").param("credential", "private-fixture"))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    final View saved = notifications.list("blog").getFirst();
    assertThat(settings.boardOverrides(board).publishBlog()).isFalse();
    mvc.perform(submit(page, general).param("testingBranch", "gh-pages"))
        .andExpect(redirectedUrl(general));
    mvc.perform(submit(page, publishing).param("publishBlog", "true"))
        .andExpect(status().isBadRequest()).andExpect(content().string(
            containsString("Choose another testing branch")));
    assertThat(home.resolve("blog-settings.yml")).doesNotExist();
    mvc.perform(submit(page, general).param("testingBranch", "qa"))
        .andExpect(redirectedUrl(general));
    mvc.perform(submit(page, publishing).param("publishBlog", "true")
            .param("includeBlogDetails", "true").param("testingBranch", "ignored"))
        .andExpect(redirectedUrl(path));
    assertThat(settings.boardOverrides(board).testingBranch()).contains("qa");
    mvc.perform(submit(page, general).param("testingBranch", "test"))
        .andExpect(redirectedUrl(general));
    assertThat(settings.boardOverrides(board)).isEqualTo(BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).publishBlog(true).includeBlogDetails(true).build());
    final String enabled = mvc.perform(get(path).param("edit", id.toString()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(enabled).containsPattern("id=\"saved-announcements\"[^>]*hidden")
        .containsPattern("id=\"announcement-warning\"[^>]*hidden")
        .containsPattern("name=\"withdrawal\"[^>]*checked").doesNotContain("private-fixture");
    mvc.perform(submit(page, publishing).param("includeBlogDetails", "true"))
        .andExpect(redirectedUrl(path));
    assertThat(settings.boardOverrides(board).publishBlog()).isFalse();
    assertThat(settings.boardOverrides(board).includeBlogDetails()).isTrue();
    assertThat(notifications.list("blog")).containsExactly(saved);
    notifications.remove("blog", id, saved.revision());
  }

  @Test
  void validatesIndependentPublishingBeforeReplacingSettings(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    final String path = "/r/ridge/settings/notifications";
    final String save = path + "/publishing";
    final Path home = Files.createDirectories(runtime.resolve("boards/ridge"));
    Files.createDirectory(home.resolve("checkout"));
    Files.createDirectory(home.resolve("board"));
    final BoardBaseDbo board = new BoardBaseDbo("ridge", "Ridge",
        "https://github.com/trails/ridge.git", null);
    Files.writeString(home.resolve("settings.yml"), """
        id: ridge
        name: Ridge
        gitPath: https://github.com/trails/ridge.git
        """);
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .containsPattern("value=\"SOURCE\"[^>]*checked")
        .containsPattern("id=\"repositoryUrl\"[^>]*disabled");
    final GitHubRepository target = new GitHubRepository("public", "summits");
    when(github.authorizePublication(target)).thenReturn(new GitHubInstallationToken(47, "test"));
    mvc.perform(submit(page, save).param("blogDestination", "SEPARATE")
        .param("repositoryUrl", "https://github.com/public/summits")
        .param("homepageLink", "NONE").param("publishBlog", "true"))
        .andExpect(redirectedUrl(path));
    verify(github).authorizePublication(target);
    assertThat(settings.blog(board).destination()).isEqualTo(target.cloneUrl());
    assertThat(mvc.perform(get(path)).andReturn().getResponse().getContentAsString())
        .containsPattern("value=\"SEPARATE\"[^>]*checked")
        .containsPattern("value=\"NONE\"[^>]*checked").contains(target.cloneUrl());
    final Path file = home.resolve("blog-settings.yml");
    final String saved = Files.readString(file);
    when(github.authorizePublication(new GitHubRepository("private", "site")))
        .thenThrow(new GitHubAppException("Grant Contents write access."));
    for (final String invalid : List.of("", "https://example.org/public/site",
        "https://github.com/trails/RIDGE", "https://github.com/private/site")) {
      mvc.perform(submit(page, save).param("blogDestination", "SEPARATE")
          .param("repositoryUrl", invalid)).andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("board-form-error")));
    }
    mvc.perform(submit(page, save).param("homepageLink", "OTHER")
        .param("otherUrl", "javascript:alert(1)")).andExpect(status().isBadRequest());
    assertThat(Files.readString(file)).isEqualTo(saved);
    verify(git).verifyBoard(home.resolve("board"), board.gitPath());
    verifyNoMoreInteractions(git);
  }

  @Test
  void confirmsOnlyTheLatestReviewInThisSession(@Autowired MockMvc mvc) throws Exception {
    final String path = "/r/summit/settings/notifications";
    final Path home = Files.createDirectories(runtime.resolve("boards/summit"));
    Files.createDirectory(home.resolve("checkout"));
    Files.createDirectory(home.resolve("board"));
    Files.writeString(home.resolve("settings.yml"), """
        id: summit
        name: Summit
        gitPath: https://github.com/trailworks/summit.git
        """);
    Files.writeString(home.resolve("blog-settings.yml"), """
        repository: https://github.com/trailworks/summit.git
        publish: true
        details: false
        """);
    final MvcResult standalone = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(standalone.getResponse().getContentAsString()).contains("One-way change")
        .containsPattern("id=\"homepage-review\"[^>]*disabled")
        .containsPattern("id=\"homepage-create\"[^>]*disabled");
    mvc.perform(submit(standalone, path + "/homepage/review")).andExpect(status().isBadRequest());
    verifyNoInteractions(website);
    mvc.perform(submit(standalone, path + "/publishing").param("publishBlog", "true")
        .param("integrate", "true")).andExpect(redirectedUrl(path));
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).doesNotContain("One-way change")
        .doesNotContainPattern("id=\"homepage-review\"[^>]*disabled");
    final HomepageReview review = new HomepageReview("trailworks/summit", "main", "a".repeat(40),
        List.of(new HomepageReview.File("website/index.html", HomepageReview.Change.OVERWRITE,
            "blob")));
    when(website.review(any(), any())).thenReturn(review);
    final String endpoint = path + "/homepage/review";
    final String first = mvc.perform(submit(page, endpoint)).andExpect(status().isOk())
        .andExpect(jsonPath("$.review.branch").value("main"))
        .andExpect(jsonPath("$.review.files[0].change").value("OVERWRITE"))
        .andReturn().getResponse().getContentAsString();
    final String second = mvc.perform(submit(page, endpoint)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final ObjectMapper json = new ObjectMapper();
    final String key = json.readTree(second).path("key").asText();
    final String replace = path + "/homepage/replace";
    mvc.perform(submit(page, replace).param("confirmation", json.readTree(first).path("key")
        .asText())).andExpect(status().isBadRequest());
    verify(website, never()).install(any(), any(), any());
    when(website.install(any(), any(), eq(Optional.of(review))))
        .thenReturn(new HomepageResult("Committed", Optional.of("https://github.com/commit")));
    mvc.perform(submit(page, replace).param("confirmation", key)).andExpect(status().isOk())
        .andExpect(jsonPath("$.commitUrl").value("https://github.com/commit"));
    mvc.perform(submit(page, replace).param("confirmation", key)).andExpect(status().isBadRequest());
    verify(website).install(any(), any(), eq(Optional.of(review)));
  }

  @Test
  void publishingRequiresARegisteredGithubRepository(@Autowired MockMvc mvc) throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final MvcResult page = mvc.perform(get(path)).andReturn();
    mvc.perform(submit(page, path + "/publishing").param("publishBlog", "true"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("registered GitHub repository")));
    assertThat(runtime.resolve("boards/team/blog-settings.yml")).doesNotExist();
  }

  private static void assertDestinationSaves(String html, String label) {
    final String save = "name=\"choice\" value=\"SAVE\">" + label + "</button>";
    assertThat(html).containsSubsequence("id=\"destination-editor\"", save, "id=\"name\"",
        "id=\"canaiUrl\"", save, "</form>");
    assertThat(html.split(save, -1)).hasSize(3);
  }

  @Test
  void notificationsUseLocalPrivateSettingsAndExplicitBoardOverrides(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings, @Autowired NotificationProblems problems)
      throws Exception {
    registerBoard();
    final String path = "/settings/notifications";
    final String boardPath = BOARD_SETTINGS + "/notifications";
    final UUID id = UUID.randomUUID();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains("<h1>Notifications</h1>")
        .doesNotContain("publishBlog", "Blog publishing is off", "board-sounds");
    assertDestinationSaves(page.getResponse().getContentAsString(), "Save destination");
    mvc.perform(post(path).param("destination", id.toString()).param("choice", "SAVE"))
        .andExpect(status().isForbidden());
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Public news").param("enabled", "on").param("provider", "Simulation")
            .param("publication", "on").param("address", "hidden-route")
            .param("dreamFinding", "on")
            .param("filterExcitement", "true").param("level-EXCITING", "on")
            .param("level-UNEXCITING", "on")
            .param("credential", "hidden-credential"))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    final View inherited = settings.list("team").getFirst();
    assertThat(inherited.inherited()).isTrue();
    assertThat(inherited.destination().events().dreamFinding()).isTrue();
    assertThat(inherited.destination().events().publication()).isTrue();
    assertThat(inherited.destination().events().levels())
        .containsExactlyInAnyOrder(Excitement.EXCITING, Excitement.UNEXCITING);
    assertThat(inherited.destination().events().approval()).isFalse();
    assertThat(inherited.destination().events().needsInput()).isFalse();
    mvc.perform(get(boardPath)).andExpect(content().string(
        containsString("id=\"saved-announcements\" role=\"status\">")));
    final String html = mvc.perform(get(boardPath).param("edit", id.toString()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertDestinationSaves(html, "Save board override");
    assertThat(html).contains("id=\"board-sounds\"", "data-board=\"team\"", "id=\"mute-board\"",
        "id=\"investigation_answer\"", "id=\"ticket_goes_need_input\"",
        "id=\"ticket_goes_manual_test\"", "id=\"deploy_now\"", "src=\"/board-sounds.js\"")
        .doesNotContain("id=\"whip\"");
    assertThat(html).contains("Public news", "Inherited app default",
            "Send test", "Blog publishing is off.", "Private alerts still work.")
        .doesNotContain("hidden-route", "hidden-credential", "name=\"action\"");
    mvc.perform(submit(page, boardPath).param("choice", "SAVE").param("destination", id.toString())
            .param("revision", inherited.revision().toString()).param("name", "Local")
            .param("provider", "Simulation").param("hookFailure", "on")
            .param("filterExcitement", "true")
            .param("needsInput", "on").param("manualTest", "on").param("executionFailure", "on")
            .param("ticketClosed", "on").param("investigationAnswer", "on")
            .param("boardProblem", "on").param("canaiUrl", "https://host.example/canai/"))
        .andExpect(status().is3xxRedirection());
    final View local = settings.list("team").getFirst();
    assertThat(local.destination().events().hookFailure()).isTrue();
    assertThat(local.destination().events().dreamFinding()).isFalse();
    assertThat(local.destination().events().levels()).isEmpty();
    assertThat(local.destination().events().needsInput()).isTrue();
    assertThat(local.destination().events().manualTest()).isTrue();
    assertThat(local.destination().events().executionFailure()).isTrue();
    assertThat(local.destination().events().ticketClosed()).isTrue();
    assertThat(local.destination().events().investigationAnswer()).isTrue();
    assertThat(local.destination().events().boardProblem()).isTrue();
    assertThat(local.destination().events().publication()).isFalse();
    assertThat(local.destination().canaiUrl()).isEqualTo("https://host.example/canai");
    assertThat(local.destination().enabled()).isFalse();
    assertThat(settings.list("").getFirst().destination().enabled()).isTrue();
    assertThat(settings.target("team", id).orElseThrow().access().credential())
        .isEqualTo("hidden-credential");
    mvc.perform(submit(page, boardPath).param("choice", "TEST").param("destination", id.toString())
            .param("revision", local.revision().toString()))
        .andExpect(status().is3xxRedirection());
    assertThat(problems.testStatus("team", local)).isEqualTo("Test queued");
    final String override = mvc.perform(get(boardPath).param("edit", id.toString()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(override).contains("Board override", "Restore app default", "Test queued")
        .doesNotContain("hidden-route", "hidden-credential", "id=\"saved-announcements\"");
    assertDestinationSaves(override, "Save destination");
    assertThat(settings.list("other")).containsExactly(inherited);
    mvc.perform(submit(page, boardPath).param("choice", "REMOVE")
            .param("destination", id.toString()).param("revision", local.revision().toString()))
        .andExpect(redirectedUrl(boardPath));
    assertThat(settings.list("team")).containsExactly(inherited);
    settings.remove("", id, inherited.revision());
    assertThat(runtime.resolve("boards/team/checkout/notifications")).doesNotExist();
    assertThat(runtime.resolve("boards/team/board/notifications")).doesNotExist();
  }

  @Test
  void guardedIntegrationFailuresIdentifyFieldsWithoutReturningPrivateValues(@Autowired MockMvc mvc)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final String secret = "private-fixture";
    final String destination = UUID.randomUUID().toString();
    fieldFailure(mvc, submit(page, path).param("choice", "SAVE").param("destination", destination)
        .param("provider", "Discord").param("name", "Alerts").param("address", secret), "address");
    fieldFailure(mvc, submit(page, path).param("choice", "SAVE").param("destination", destination)
        .param("provider", "Slack").param("name", "Alerts").param("address", "C123")
        .param("credential", secret), "credential");
    fieldFailure(mvc, submit(page, path).param("choice", "SAVE").param("destination", destination)
        .param("provider", "Simulation").param("canaiUrl", "https://user:" + secret + "@test"),
        "canaiUrl");
    fieldFailure(mvc, submit(page, path + "/bots").param("choice", "SAVE")
        .param("provider", "Discord").param("name", secret).param("botToken", secret), "name");
    for (final String field : List.of("fingerprints", "plainRooms")) {
      fieldFailure(mvc, submit(page, path + "/matrix").param("choice", "CREATE")
          .param("name", "Sender").param("homeserver", "https://example.test")
          .param("sender", "@bot:test").param("device", "DEVICE").param("accessToken", secret)
          .param(field, secret), field);
    }
    fieldFailure(mvc, submit(page, BOARD_SETTINGS + "/youtube/enable")
        .param("authorization", destination).param("title", "Recording").param("consent", "true")
        .param("description", "<" + secret).param("visibility", "private")
        .param("kids", "false").param("synthetic", "false"), "description");
    verifyNoInteractions(matrix, youtube);
  }

  private static void fieldFailure(MockMvc mvc, MockHttpServletRequestBuilder request, String field)
      throws Exception {
    final MvcResult result = mvc.perform(request.header("X-Canai-Form", "1"))
        .andExpect(status().isBadRequest()).andReturn();
    assertThat(result.getResponse().getContentAsString())
        .contains("data-error-for=\"" + field + "\"")
        .doesNotContain("private-fixture");
    assertThat(result.getFlashMap().keySet()).isEmpty();
  }

  @Test
  void boardDestinationKeepsSubscriptionsAndAccessPrivate(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings) throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final UUID id = UUID.randomUUID();
    final String token = "xoxb-private-fixture";
    mvc.perform(get(BOARD_SETTINGS)).andExpect(content().string(containsString(path)));
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String editor = page.getResponse().getContentAsString();
    assertThat(editor).containsSubsequence("Display name", "Provider", "Homeserver URL", "Room ID",
        "Channel ID", "Bot token", "Subscriptions", "Public blog announcements", "Private alerts",
        "Canai URL");
    mvc.perform(submit(page, path).header("X-Canai-Form", "1")
            .param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Team alerts").param("provider", "Slack")
            .param("address", "#private").param("credential", token))
        .andExpect(status().isBadRequest()).andExpect(content().string(containsString("channel ID")))
        .andExpect(content().string(containsString("role=\"alert\"")))
        .andExpect(content().string(containsString("data-error-for=\"address\"")))
        .andExpect(content().string(not(containsString("#private"))))
        .andExpect(content().string(not(containsString(token))));
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Team alerts").param("provider", "Slack").param("needsInput", "on")
            .param("address", "GTEAM").param("credential", token))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    final NotificationSettings.Target first = settings.target("team", id).orElseThrow();
    try {
      final String html = mvc.perform(get(path).param("edit", id.toString()))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      assertThat(html).contains("Board only", "Remove destination", "data-saved=\"Slack\"")
          .doesNotContain(token, "GTEAM", "Restore app default");
      assertThat(settings.target("", id)).isEmpty();
      assertThat(settings.target("other", id)).isEmpty();
      mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
              .param("revision", first.revision().toString()).param("name", "Team updates")
              .param("provider", "Slack").param("manualTest", "on"))
          .andExpect(redirectedUrl(path + "?edit=" + id));
      final NotificationSettings.Target updated = settings.target("team", id).orElseThrow();
      assertThat(updated.access()).isEqualTo(first.access());
      assertThat(updated.destination().events().needsInput()).isFalse();
      assertThat(updated.destination().events().manualTest()).isTrue();
    } finally {
      settings.remove("team", id, settings.target("team", id).orElseThrow().revision());
    }
  }

  @Test
  void slackSettingsValidatePrivatelyAndTestTheSavedDestination(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings, @Autowired NotificationProblems problems)
      throws Exception {
    final String path = "/settings/notifications";
    final UUID id = UUID.randomUUID();
    final String token = "xoxb-private-fixture";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains("Slack", "chat:write",
        "Channel ID", "Bot User OAuth Token", "No history access");
    final MvcResult invalid = mvc.perform(submit(page, path)
            .param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Slack news").param("provider", "Slack")
            .param("address", "#private").param("credential", token))
        .andExpect(redirectedUrl(path)).andReturn();
    assertThat(invalid.getFlashMap().toString()).contains("channel ID")
        .doesNotContain("#private", token);
    assertThat(settings.target("", id)).isEmpty();
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Slack news").param("provider", "Slack").param("approval", "on")
            .param("address", "CNEWS").param("credential", token))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    final UUID revision = settings.target("", id).orElseThrow().revision();
    try {
      final String html = mvc.perform(get(path).param("edit", id.toString()))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      assertThat(html).contains("Slack news", "Send test", "Disabled")
          .doesNotContain(token, "CNEWS");
      mvc.perform(submit(page, path).param("choice", "TEST").param("destination", id.toString())
              .param("revision", revision.toString()))
          .andExpect(redirectedUrl(path + "?edit=" + id));
      assertThat(problems.testStatus("", id)).isEqualTo("Test queued");
    } finally {
      settings.remove("", id, revision);
    }
  }

  @Test
  void sharedMatrixEditorOnlyChangesLocalPreferences(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings) throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final UUID id = UUID.randomUUID();
    final UUID device = UUID.randomUUID();
    final String edit = path + "?edit=" + id;
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(submit(page, path).param("choice", "SAVE").param("name", "Shared news")
            .param("destination", id.toString()).param("provider", "Matrix").param("clear", "on"))
        .andExpect(redirectedUrl(edit));
    final UUID route = settings.target("team", id).orElseThrow().route();
    NotificationFixture.share(runtime, "team", id, route, device, "!room:private.test");
    final String revision = settings.target("team", id).orElseThrow().revision().toString();
    final String form = mvc.perform(get(edit)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(form).contains("Shared from owner", "Enable notifications", "Shared news")
        .doesNotContain("private.test", device.toString(), "Homeserver URL", "Room ID",
            "New sender", "Review devices");
    mvc.perform(get(path + "/matrix/devices/" + id)).andExpect(status().isNotFound());
    mvc.perform(submit(page, path).header("X-Canai-Form", "1")
            .param("choice", "CONNECT").param("name", "Shared news").param("provider", "Matrix")
            .param("destination", id.toString()).param("revision", revision)
            .param("matrixSession", "password").param("room", "!other:test"))
        .andExpect(status().isBadRequest()).andExpect(content().string(containsString("fixed")));
    verifyNoInteractions(matrix);
    mvc.perform(submit(page, path).param("choice", "SAVE").param("name", "Updated news")
            .param("destination", id.toString()).param("revision", revision)
            .param("provider", "Matrix").param("needsInput", "on").param("trustAllDevices", "on"))
        .andExpect(redirectedUrl(edit));
    final NotificationSettings.Target saved = settings.target("team", id).orElseThrow();
    assertThat(saved.destination().enabled()).isFalse();
    assertThat(saved.destination().events().needsInput()).isTrue();
    assertThat(saved.access().address())
        .isEqualTo("managed owner " + device + " !room:private.test");
    assertThat(saved.access().trustAllDevices()).isTrue();
    settings.remove("team", id, saved.revision());
  }

  @Test
  void boardMatrixSessionsKeepSecretsOutOfFormsAndRequireExplicitRemoval(@Autowired MockMvc mvc,
      @Autowired MatrixSessions sessions, @Autowired NotificationSettings settings)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    doReturn(new MatrixLogin.Reply("IDENTIFIED", null),
        new MatrixLogin.Reply("ENCRYPTED", null),
        new MatrixLogin.Reply("IDENTIFIED", null)).when(matrix).check(any());
    final String manage = path + "/matrix";
    final MvcResult page = mvc.perform(get(manage)).andExpect(status().isOk()).andReturn();
    assertSessionSaves(page.getResponse().getContentAsString(), "CREATE");
    mvc.perform(post(manage).param("choice", "CREATE")).andExpect(status().isForbidden());
    final String fingerprint = "B".repeat(43);
    mvc.perform(submit(page, manage).param("choice", "CREATE").param("name", "Bulletins")
        .param("homeserver", "https://private.test").param("sender", "@bot:private.test")
        .param("device", "PRIVATE123").param("accessToken", "private-token")
        .param("fingerprints", "@reader:private.test ID " + fingerprint))
        .andExpect(redirectedUrl(manage));
    final MatrixSessions.View device = sessions.list("team").getFirst();
    final String id = device.id().toString();
    final UUID destination = UUID.randomUUID();
    mvc.perform(submit(page, path).param("choice", "SAVE").param("provider", "Matrix")
        .param("destination", destination.toString()).param("name", "Bulletin room")
        .param("room", "!news:private.test").param("matrixSession", id))
        .andExpect(redirectedUrl(path + "?edit=" + destination));
    for (final String url : List.of(manage + "?edit=" + id, path + "?edit=" + destination)) {
      final String html = mvc.perform(get(url)).andExpect(status().isOk()).andReturn()
          .getResponse().getContentAsString();
      assertThat(html).contains("Bulletins", "Bulletin room")
          .doesNotContain("private.test", "private-token", fingerprint, "PRIVATE123");
      if (url.startsWith(manage)) {
        assertSessionSaves(html, "UPDATE");
        assertThat(html).doesNotContain("Remove session");
      }
    }
    mvc.perform(submit(page, manage).param("choice", "UPDATE").param("name", "Bulletins")
        .param("deviceSession", id).param("revision", device.revision().toString())
        .param("accessToken", "replacement-token")).andExpect(redirectedUrl(manage));
    final MatrixSessions.View updated = sessions.list("team").getFirst();
    assertThat(updated.devices()).isOne();
    settings.remove("team", destination, settings.target("team", destination)
        .orElseThrow().revision());
    mvc.perform(submit(page, manage).param("choice", "REMOVE").param("deviceSession", id)
        .param("revision", updated.revision().toString()).param("confirm", "on"))
        .andExpect(redirectedUrl(manage));
    assertThat(sessions.list("team")).isEmpty();
    assertThat(runtime.resolve("boards/team/checkout/notifications")).doesNotExist();
    assertThat(runtime.resolve("boards/team/board/notifications")).doesNotExist();
  }

  private static void assertSessionSaves(String html, String choice) {
    final String save = "value=\"" + choice + "\">Save session</button>";
    assertThat(html).containsSubsequence("id=\"editor\"", save, "id=\"name\"",
        "id=\"fingerprints\"", "id=\"plainRooms\"", save, "</form>");
    assertThat(html.split("Save session", -1)).hasSize(3);
  }

  @Test
  void matrixPolicySavesWithoutReconnectingAndOnlyAcceptsUnpinnedDevices(@Autowired MockMvc mvc,
      @Autowired MatrixSessions sessions, @Autowired NotificationSettings settings)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final UUID destination = UUID.randomUUID();
    final String inspect = path + "/matrix/devices/" + destination;
    final String editor = path + "?edit=" + destination;
    final String name = "Release news";
    doReturn(new MatrixLogin.Reply("ENCRYPTED", "fixture-token")).when(matrix).check(any());
    mvc.perform(submit(page, path).param("choice", "CONNECT").param("provider", "Matrix")
        .param("destination", destination.toString()).param("name", name)
        .param("homeserver", "https://example.test").param("sender", "@news:test")
        .param("matrixSession", "password").param("matrixPassword", "fixture-password")
        .param("room", "!news:test").param("trustAllDevices", "on"))
        .andExpect(redirectedUrl(editor)).andExpect(result ->
            assertThat(result.getFlashMap().get("notificationNotice").toString())
                .contains("accepts valid devices automatically"));
    final View room = settings.list("team").stream()
        .filter(view -> view.destination().id().equals(destination)).findFirst().orElseThrow();
    final UUID sender = room.matrixSession().orElseThrow();
    final Path state = sessions.use(settings.matrixRoute("team", destination, room.revision()),
        (root, address) -> root.resolve("state-" + address.device()));
    final Path inventory;
    try (final Stream<Path> files = Files.list(state)) {
      inventory = state.resolve(files.findFirst().orElseThrow().getFileName().toString()
          .replace("encrypted-", "devices-"));
    }
    Files.move(Files.createTempFile(state, "query", ".tmp"), inventory);
    Files.writeString(inventory, """
        {"checked":1234567,"identity":"%s","devices":[
          {"account":"@reader:test","device":"PHONE","fingerprint":"%s"}]}
        """.formatted("A".repeat(43), "B".repeat(43)));
    for (final boolean enabled : new boolean[]{false, true}) {
      final UUID revision = settings.target("team", destination).orElseThrow().revision();
      final MockHttpServletRequestBuilder save = submit(page, path)
          .param("choice", "SAVE").param("provider", "Matrix").param("name", name)
          .param("destination", destination.toString()).param("revision", revision.toString())
          .param("matrixSession", sender.toString());
      if (enabled) {
        save.param("trustAllDevices", "on");
      }
      mvc.perform(save).andExpect(redirectedUrl(editor));
      final String form = mvc.perform(get(editor)).andExpect(status().isOk()).andReturn()
          .getResponse().getContentAsString();
      final String review = mvc.perform(get(inspect)).andExpect(status().isOk()).andReturn()
          .getResponse().getContentAsString();
      assertThat(form).contains("Trust all devices in this room", "unauthorized device");
      assertThat(form.contains("Delivery blocked")).isEqualTo(!enabled);
      assertThat(review).contains("Verify fingerprint",
          enabled ? "Automatically accepted" : "Unverified");
      assertThat(review.contains("disabled=\"disabled\">Send test")).isEqualTo(!enabled);
    }
    verify(matrix, times(1)).check(any());
    final UUID revision = settings.target("team", destination).orElseThrow().revision();
    settings.remove("team", destination, revision);
    final MatrixSessions.View last = sessions.list("team").stream()
        .filter(view -> view.id().equals(sender)).findFirst().orElseThrow();
    assertThat(last.devices()).isZero();
    settings.removeMatrixSession("team", sender, last.revision());
  }

  @Test
  void reviewsOnlyFreshKeysAndRevokesTrustWithoutChangingTheDestination(@Autowired MockMvc mvc,
      @Autowired MatrixSessions sessions, @Autowired NotificationSettings settings)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final UUID destination = UUID.randomUUID();
    final String inspect = path + "/matrix/devices/" + destination;
    doReturn(new MatrixLogin.Reply("ENCRYPTED", "private-token")).when(matrix).check(any());
    mvc.perform(submit(page, path).param("choice", "CONNECT").param("provider", "Matrix")
        .param("destination", destination.toString()).param("name", "Review room")
        .param("homeserver", "https://private.test").param("sender", "@sender:test")
        .param("matrixSession", "password").param("matrixPassword", "secret-password")
        .param("room", "!review:test")).andExpect(redirectedUrl(path + "?edit=" + destination));
    final View room = settings.list("team").stream()
        .filter(view -> view.destination().id().equals(destination)).findFirst().orElseThrow();
    final String revision = room.revision().toString();
    final MatrixSessions.View original = sessions.list("team").stream()
        .filter(view -> room.matrixSession().orElseThrow().equals(view.id()))
        .findFirst().orElseThrow();
    final String version = original.revision().toString();
    final String fingerprint = "B".repeat(43);
    final String replacement = "C".repeat(43);
    final String recipient = "@reader:test";
    final Path state = sessions.use(settings.matrixRoute("team", destination, room.revision()),
        (root, address) -> root.resolve("state-" + address.device()));
    final Path inventory;
    try (final Stream<Path> files = Files.list(state)) {
      inventory = state.resolve(files.findFirst().orElseThrow().getFileName().toString()
          .replace("encrypted-", "devices-"));
    }
    final String result = """
        {"checked":1234567,"identity":"%s","devices":[
          {"account":"@reader:test","device":"PHONE","fingerprint":"%s"},
          {"account":"@reader:test","device":"MISSING","fingerprint":""}]}
        """;
    doReturn(DeliveryFeedback.ENCRYPTED).when(discovery).refresh(any(), any());
    mvc.perform(get(inspect)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Refresh devices")));
    mvc.perform(post(inspect).param("revision", revision).param("choice", "REFRESH"))
        .andExpect(status().isForbidden());
    mvc.perform(submit(page, inspect).param("revision", revision).param("choice", "REFRESH"))
        .andExpect(redirectedUrl(inspect));
    Files.move(Files.createTempFile(state, "query", ".tmp"), inventory);
    Files.writeString(inventory, result.formatted("A".repeat(43), fingerprint));
    final String html = mvc.perform(get(inspect)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).contains("Encrypted room", "A".repeat(43), fingerprint, recipient,
        "Unverified", "PHONE", "Missing").doesNotContain("private-token", "secret-password");
    mvc.perform(submit(page, inspect).param("revision", revision).param("choice", "VERIFY")
        .param("sessionRevision", version).param("account", recipient).param("device", "PHONE")
        .param("compared", "on").param("fingerprint", replacement))
        .andExpect(redirectedUrl(inspect));
    assertThat(sessions.list("team")).contains(original);
    mvc.perform(submit(page, inspect).param("revision", revision).param("choice", "VERIFY")
        .param("sessionRevision", version).param("account", recipient).param("device", "PHONE")
        .param("compared", "on").param("fingerprint", fingerprint))
        .andExpect(redirectedUrl(inspect));
    mvc.perform(get(inspect)).andExpect(content().string(containsString("Trusted")));
    Files.writeString(inventory, result.formatted("A".repeat(43), replacement));
    mvc.perform(get(inspect)).andExpect(content().string(containsString("Changed")));
    final UUID trusted = sessions.review(settings.matrixRoute("team", destination, room.revision()))
        .revision();
    mvc.perform(submit(page, inspect).param("revision", revision).param("choice", "REMOVE")
        .param("sessionRevision", trusted.toString()).param("account", recipient)
        .param("device", "PHONE").param("fingerprint", fingerprint))
        .andExpect(redirectedUrl(inspect));
    mvc.perform(get(inspect)).andExpect(content().string(containsString("Unverified")))
        .andExpect(content().string(not(containsString(fingerprint))));
    assertThat(settings.list("team")).contains(room);
    settings.remove("team", destination, room.revision());
    final MatrixSessions.View last = sessions.list("team").stream()
        .filter(view -> view.id().equals(original.id())).findFirst().orElseThrow();
    settings.removeMatrixSession("team", last.id(), last.revision());
  }

  @Test
  void connectsBoardSenderAndPreservesWorkingRouteOnFailure(@Autowired MockMvc mvc,
      @Autowired MatrixSessions sessions, @Autowired NotificationSettings settings)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final UUID destination = UUID.randomUUID();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    doReturn(new MatrixLogin.Reply("PLAIN", "device-secret"),
        new MatrixLogin.Reply("IDENTITY", null),
        new MatrixLogin.Reply("AUTH", null)).when(matrix).check(any());
    mvc.perform(submit(page, path).param("choice", "CONNECT").param("provider", "Matrix")
        .param("destination", destination.toString()).param("name", "Announcements")
        .param("homeserver", "https://intranet:9443/chat/").param("sender", "@bot:private")
        .param("matrixSession", "password").param("matrixPassword", "secret-password")
        .param("room", "!one:private").param("allowPlain", "on"))
        .andExpect(redirectedUrl(path + "?edit=" + destination));
    final MatrixSessions.View sender = sessions.list("team").getFirst();
    assertThat(sender.rooms()).isOne();
    final NotificationSettings.Target saved = settings.target("team", destination).orElseThrow();
    final String html = mvc.perform(get(path).param("edit", destination.toString()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Reconnect", "Unencrypted delivery allowed", "Send test")
        .doesNotContain("secret-password", "device-secret", "intranet", "!one:private");
    mvc.perform(submit(page, path).header("X-Canai-Form", "1").param("choice", "CONNECT")
        .param("destination", destination.toString()).param("name", "Replacement")
        .param("provider", "Matrix").param("revision", saved.revision().toString())
        .param("homeserver", "https://intranet:9443/chat").param("sender", "@bot:private")
        .param("matrixSession", "token").param("accessToken", "wrong-secret")
        .param("device", "OTHER").param("room", "!two:private"))
        .andExpect(status().isBadRequest()).andExpect(content().string(containsString("mismatch")))
        .andExpect(content().string(not(containsString("wrong-secret"))));
    mvc.perform(submit(page, path + "/matrix").param("choice", "UPDATE")
        .param("deviceSession", sender.id().toString()).param("name", "Announcements")
        .param("revision", sender.revision().toString()).param("accessToken", "expired"))
        .andExpect(redirectedUrl(path + "/matrix"));
    assertThat(settings.target("team", destination)).contains(saved);
    assertThat(sessions.list("team")).containsExactly(sender);
    settings.remove("team", destination, saved.revision());
    settings.removeMatrixSession("team", sender.id(), sender.revision());
  }

  @Test
  void replacesTokenReusesSenderAndExplainsFailedRoomChecks(@Autowired MockMvc mvc,
      @Autowired MatrixSessions sessions, @Autowired NotificationSettings settings)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final UUID destination = UUID.randomUUID();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    try (final MatrixHomeserver server = new MatrixHomeserver()) {
      doAnswer(call -> server.login.check(call.getArgument(0)))
          .when(matrix).check(any());
      mvc.perform(submit(page, path).param("choice", "CONNECT").param("provider", "Matrix")
          .param("destination", destination.toString()).param("name", "Announcements")
          .param("homeserver", server.url()).param("sender", "@bot:test")
          .param("matrixSession", "token").param("accessToken", "fixture-token")
          .param("device", "DEVICE").param("room", "!one:test").param("allowPlain", "on"))
          .andExpect(redirectedUrl(path + "?edit=" + destination));
      final MatrixSessions.View before = sessions.list("team").getFirst();
      mvc.perform(submit(page, path + "/matrix").param("choice", "UPDATE")
          .param("deviceSession", before.id().toString()).param("name", "Announcements")
          .param("revision", before.revision().toString()).param("accessToken", "replacement"))
          .andExpect(redirectedUrl(path + "/matrix"));
      assertThat(server.requests()).containsExactly("GET account/whoami",
          "GET rooms/!one:test/state", "GET account/whoami");
      final MatrixSessions.View sender = sessions.list("team").getFirst();
      assertThat(sender.revision()).isNotEqualTo(before.revision());
      final UUID revision = settings.target("team", destination).orElseThrow().revision();
      mvc.perform(reconnect(page, path, destination, revision, sender.id()))
          .andExpect(status().isNoContent())
          .andExpect(header().string("X-Canai-Location", path + "?edit=" + destination));
      assertThat(server.usedToken("replacement")).isTrue();
      final NotificationSettings.Target saved = settings.target("team", destination).orElseThrow();
      for (final int code : List.of(403, 404, 200)) {
        if (code == 200) {
          server.leaveRoom();
        } else {
          server.rejectState(code);
        }
        final String explanation = switch (code) {
          case 403 -> "denied access to room state";
          case 404 -> "Room not found";
          default -> "has not joined";
        };
        final String error = mvc.perform(reconnect(page, path, destination, saved.revision(),
            sender.id())).andExpect(status().isBadRequest()).andReturn()
            .getResponse().getContentAsString();
        assertThat(error).contains(explanation).doesNotContain("private-response", "fixture-token",
            "replacement", "fixture password", "!one:test");
      }
      assertThat(server.requests()).containsOnly("GET account/whoami", "GET rooms/!one:test/state");
      assertThat(settings.target("team", destination)).contains(saved);
      assertThat(sessions.list("team")).containsExactly(sender);
      settings.remove("team", destination, saved.revision());
      settings.removeMatrixSession("team", sender.id(), sender.revision());
    }
  }

  private MockHttpServletRequestBuilder reconnect(MvcResult page, String path, UUID destination,
      UUID revision, UUID sender) {
    return submit(page, path).header("X-Canai-Form", "1").param("choice", "CONNECT")
        .param("destination", destination.toString()).param("name", "Announcements")
        .param("provider", "Matrix").param("revision", revision.toString())
        .param("matrixSession", sender.toString()).param("room", "!one:test");
  }

  @Test
  void matrixRequiresCompletePrivateRouteAndHidesItOnReopen(@Autowired MockMvc mvc,
      @Autowired NotificationSettings settings) throws Exception {
    final String path = "/settings/notifications";
    final UUID id = UUID.randomUUID();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Matrix news").param("provider", "Matrix")
            .param("homeserver", "http://example.org"))
        .andExpect(redirectedUrl(path));
    assertThat(settings.target("", id)).isEmpty();
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "SAVE")
            .param("name", "Matrix news").param("provider", "Matrix")
            .param("homeserver", "https://private.test").param("sender", "@bot:private.test")
            .param("device", "BOT123").param("room", "!room:private.test")
            .param("credential", "ignored-secret"))
        .andExpect(redirectedUrl(path + "?edit=" + id));
    final NotificationSettings.Target target = settings.target("", id).orElseThrow();
    assertThat(target.access().credential()).isEmpty();
    assertThat(target.access().address()).contains("!room:private.test");
    final String html = mvc.perform(get(path).param("edit", id.toString()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Matrix news", "Connection untested", "Homeserver URL", "Room ID")
        .doesNotContain("private.test", "BOT123", "ignored-secret");
    mvc.perform(submit(page, path).param("destination", id.toString()).param("choice", "REMOVE")
        .param("revision", target.revision().toString())).andExpect(redirectedUrl(path));
  }

  @Test
  void botConnectionsStayPrivateToTheRegisteredBoard(@Autowired MockMvc mvc,
      @Autowired BotConnections bots, @Autowired NotificationSettings destinations)
      throws Exception {
    registerBoard();
    final String path = BOARD_SETTINGS + "/notifications";
    final String other = "/r/another/settings/notifications";
    final Path home = Files.createDirectories(runtime.resolve("boards/another"));
    Files.createDirectories(home.resolve("checkout"));
    Files.createDirectories(home.resolve("board"));
    Files.writeString(home.resolve("settings.yml"), """
        id: another
        name: Another
        gitPath: https://github.com/team/another.git
        """);
    final MvcResult page = mvc.perform(get(path + "/bots")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Bot User OAuth Token"))).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .containsOnlyOnce("Verify and save connection")
        .containsSubsequence("id=\"token\"", "Verify and save connection", "</form>");
    mvc.perform(post(path + "/bots").param("choice", "SAVE")).andExpect(status().isForbidden());
    when(verification.identity("Slack", "xoxb-private")).thenReturn("T1/B2");
    mvc.perform(submit(page, path + "/bots").param("choice", "SAVE").param("provider", "Slack")
        .param("botToken", "xoxb-private").param("name", "Local sender"))
        .andExpect(redirectedUrl(path + "/bots"));
    final BotConnections.View bot = bots.list("team").getFirst();
    verify(verification).identity("Slack", "xoxb-private");
    final String key = bot.id().toString();
    mvc.perform(get(other + "/bots")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Local sender"))));
    mvc.perform(get(other + "/bots").param("edit", key)).andExpect(status().isNotFound());
    for (final String action : List.of("SAVE", "REMOVE")) {
      mvc.perform(submit(page, other + "/bots").param("choice", action).param("connection", key)
          .param("revision", bot.revision().toString()).param("confirm", "true")
          .param("name", "Renamed").param("provider", "Slack"))
          .andExpect(result -> assertThat(result.getFlashMap().get("botError")).isNotNull());
    }
    assertThat(bots.list("another")).isEmpty();
    assertThat(bots.list("team")).containsExactly(bot);
    final UUID destination = UUID.randomUUID();
    for (final String scope : List.of(other, "/settings/notifications", path)) {
      mvc.perform(submit(page, scope).header("X-Canai-Form", "1").param("choice", "SAVE")
          .param("name", "Bot alerts").param("provider", scope.equals(path) ? "Discord" : "Slack")
          .param("destination", destination.toString()).param("botConnection", key)
          .param("address", "C123")).andExpect(status().isBadRequest())
          .andExpect(content().string(not(containsString("xoxb-private"))));
      assertThat(destinations.target(scope.equals(path) ? "team" : "another", destination))
          .isEmpty();
    }
    mvc.perform(submit(page, path).param("choice", "SAVE").param("name", "Bot alerts")
        .param("destination", destination.toString()).param("provider", "Slack")
        .param("address", "C123").param("botConnection", key))
        .andExpect(redirectedUrl(path + "?edit=" + destination));
    final String edited = mvc.perform(get(path).param("edit", destination.toString()))
        .andReturn().getResponse().getContentAsString();
    assertThat(edited).contains("Local sender", "data-saved=\"" + key + "\"")
        .doesNotContain("xoxb-private", "C123");
    final String savedRevision =
        destinations.target("team", destination).orElseThrow().revision().toString();
    mvc.perform(submit(page, path).param("choice", "SAVE").param("name", "Bot alerts")
        .param("destination", destination.toString()).param("provider", "Slack")
        .param("revision", savedRevision).param("address", "").param("manualTest", "on"))
        .andExpect(redirectedUrl(path + "?edit=" + destination));
    assertThat(destinations.target("team", destination).orElseThrow().access().credential())
        .isEqualTo("xoxb-private");
    final String linked = mvc.perform(get(path + "/bots").param("edit", key))
        .andReturn().getResponse().getContentAsString();
    assertThat(linked).contains("Bot alerts", "Change or remove")
        .doesNotContain("xoxb-private", "Remove connection");
    mvc.perform(submit(page, path + "/bots").param("choice", "REMOVE").param("connection", key)
        .param("revision", bot.revision().toString()).param("confirm", "on"))
        .andExpect(result -> assertThat(result.getFlashMap().get("botError").toString())
            .contains("Bot alerts"));
    destinations.remove("team", destination,
        destinations.target("team", destination).orElseThrow().revision());
    mvc.perform(submit(page, path + "/bots").param("choice", "REMOVE").param("connection", key)
        .param("revision", bot.revision().toString()).param("confirm", "on"))
        .andExpect(redirectedUrl(path + "/bots"));
    assertThat(bots.list("team")).isEmpty();
  }

  @Test
  void googleClientCanBeSetUpWithoutAFileAndSurvivesBlankAndInvalidEdits(@Autowired MockMvc mvc,
      @Autowired YouTubeSettings videos) throws Exception {
    final BoardBaseDbo board = registerBoard();
    final String path = BOARD_SETTINGS + "/youtube";
    final String callback = "https://canai.example:9443" + path + "/callback";
    final String client = "example.apps.googleusercontent.com";
    final MvcResult page = mvc.perform(get("https://canai.example:9443" + path))
        .andExpect(status().isOk()).andExpect(content().string(containsString(callback)))
        .andReturn();
    assertThat(page.getResponse().getContentAsString())
        .contains("AI setup prompt", "Copy prompt", "youtube.upload and youtube.readonly",
            "<code>" + callback + "</code>", "leave uploads off")
        .doesNotContain("Use the saved Google client", "on the computer running Canai");
    mvc.perform(post(path + "/client")).andExpect(status().isForbidden());
    mvc.perform(submit(page, path + "/client").param("clientId", client)
        .param("clientSecret", "first-secret").param("redirectUri", callback))
        .andExpect(redirectedUrl(path));
    final Path file = runtime.resolve("boards/team/youtube-client.yml");
    final String revision = videos.client(board).orElseThrow().revision().toString();
    fieldFailure(mvc, submit(page, path + "/client").param("revision", revision)
        .param("clientSecret", "private-fixture").param("redirectUri", "https://example.test"),
        "redirectUri");
    for (final String invalid : List.of(callback.replace("team", "another"),
        callback.replace("https", "http"), callback + "?private", callback + "#fragment")) {
      mvc.perform(submit(page, path + "/client").param("revision", revision)
          .param("clientId", client).param("clientSecret", "bad-secret")
          .param("redirectUri", invalid)).andExpect(result ->
              assertThat(result.getFlashMap().get("error").toString())
                  .contains("callback").doesNotContain("bad-secret", "first-secret"));
    }
    mvc.perform(submit(page, path + "/client").param("revision", revision)
        .param("clientId", client).param("clientSecret", "").param("redirectUri", callback))
        .andExpect(redirectedUrl(path));
    assertThat(Files.readString(file)).contains("first-secret").doesNotContain("bad-secret");
    final String saved = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
    assertThat(saved).contains("Client saved", callback, "Use the saved Google client",
        "<code>https://canai.example:9443" + path + "</code>")
        .doesNotContain("first-secret", "local-sign-in", "youtube.upload and youtube.readonly",
            "on the computer running Canai");
    assertThat(file.resolveSibling("checkout/youtube-client.yml")).doesNotExist();
    assertThat(file.resolveSibling("board/youtube-client.yml")).doesNotExist();
    when(youtube.authorize(any(), any(), any())).thenReturn(URI.create("https://example.test/"));
    mvc.perform(submit(page, path + "/authorize").param("agree", "on"))
        .andExpect(redirectedUrl(path + "/google"));
    verify(youtube).authorize(eq(new YouTubeApi.Client(client, "first-secret",
        URI.create(callback))), any(), any());
    final UUID current = videos.client(board).orElseThrow().revision();
    videos.configure(board, Optional.of(current), client, "second-secret", callback);
    assertThatThrownBy(() -> videos.connect(board, "code", "verifier", current))
        .isInstanceOf(IOException.class);
    verify(youtube, never()).exchange(any(), any(), any());

    final String local = "http://127.0.0.1:8081" + path;
    videos.configure(board, videos.client(board).map(YouTubeSettings.ClientView::revision),
        client, "", local + "/callback");
    final String html = mvc.perform(get("https://canai.example" + path))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("on the computer running Canai", "On the computer running Canai",
        "<code>" + local + "</code>", "aria-describedby=\"local-sign-in\"")
        .doesNotContain("second-secret");
  }

  @Test
  void youtubeRequiresLocalConsentForTheAuthorizedChannel(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired YouTubeSettings videos)
      throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo",
        "https://github.com/team/demo.git", null);
    final Path home = Files.createDirectories(runtime.resolve("boards/demo"));
    final Path checkout = Files.createDirectory(home.resolve("checkout"));
    Files.createDirectory(home.resolve("board"));
    Files.writeString(home.resolve("settings.yml"), """
        id: demo
        name: Demo
        gitPath: https://github.com/team/demo.git
        """);
    Files.writeString(home.resolve("youtube-client.yml"), """
        clientId: fixture
        clientSecret: local-secret
        redirectUri: http://localhost/r/demo/settings/youtube/callback
        """);
    Files.writeString(checkout.resolve("youtube-settings.yml"), "enabled: true");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().build());
    settings.savePublishing(board, true, false);
    final String path = "/r/demo/settings/youtube";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(get("/r/demo/settings/notifications"))
        .andExpect(content().string(containsString(path)));
    assertThat(page.getResponse().getContentAsString()).contains("Connect YouTube channel",
        "Off", "YouTube Terms", "<code>http://localhost" + path + "</code>")
        .doesNotContain("local-secret");
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession();
    mvc.perform(post(path + "/authorize").param("settingsToken", "bad"))
        .andExpect(status().isForbidden());
    mvc.perform(submit(page, path + "/authorize")).andExpect(redirectedUrl(path));
    verifyNoInteractions(youtube);
    when(youtube.authorize(any(), any(), any())).thenAnswer(call ->
        URI.create("https://example.test/?state=" + call.getArgument(1)));
    mvc.perform(submit(page, path + "/authorize").param("agree", "on"))
        .andExpect(redirectedUrl(path + "/google"));
    final String url = mvc.perform(get(path + "/google").session(session))
        .andReturn().getResponse().getRedirectedUrl();
    final String state = url.substring(url.indexOf('=') + 1);
    mvc.perform(get(path + "/callback").session(session).param("state", "bad"))
        .andExpect(status().isForbidden());
    when(youtube.exchange(any(), eq("code"), any()))
        .thenReturn(new YouTubeApi.Grant("grant-token", "refresh-token"));
    when(youtube.channel("grant-token")).thenReturn(new YouTubeApi.Channel("example", "Demo Lab"));
    mvc.perform(get(path + "/callback").session(session).param("state", state)
            .param("code", "code")).andExpect(redirectedUrl(path));
    mvc.perform(get(path + "/callback").session(session).param("state", state))
        .andExpect(status().isForbidden());
    assertThat(videos.view(board).enabled()).isFalse();
    final String connection = videos.view(board).authorization().orElseThrow().toString();
    final String html = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Demo Lab", "Unlisted", "Private", "Public",
        "data-choice", "data-removal=\"Demo Lab\"",
        "class=\"primary-action\" type=\"submit\">Save Google client")
        .containsOnlyOnce("Save Google client")
        .containsOnlyOnce("Save and enable uploads")
        .containsSubsequence("data-explicit-submit", "id=\"consent\"", "Save and enable uploads")
        .doesNotContain("local-secret", "grant-token", "refresh-token", "local-sign-in",
            "AI setup prompt", "youtube-setup.js");
    for (final String consent : List.of("false", "true")) {
      mvc.perform(submit(page, path + "/enable").param("authorization", connection)
              .param("title", "{caption}").param("description", "Iteration {iteration}")
              .param("visibility", "unlisted").param("kids", "false")
              .param("synthetic", "false").param("consent", consent))
          .andExpect(redirectedUrl(path));
      assertThat(videos.view(board).enabled()).isEqualTo(Boolean.parseBoolean(consent));
    }
    mvc.perform(get(path)).andExpect(content().string(containsString("Disable uploads")));
    mvc.perform(submit(page, path + "/disable").param("authorization", connection))
        .andExpect(redirectedUrl(path));
    assertThat(videos.view(board).enabled()).isFalse();
    final Path file = checkout.resolveSibling("board").resolve(CanaiDirectory.NAME)
        .resolve("board-settings.yml");
    assertThat(Files.readString(file))
        .doesNotContain("refresh-token", "youtube", "Demo Lab");
  }

  @Test
  void rejectsWritesWithoutTheFormSession(@Autowired MockMvc mvc) throws Exception {
    mvc.perform(post(MCP + "/install")).andExpect(status().isForbidden());
    mvc.perform(get("/r/unknown/settings/mcp")).andExpect(status().isNotFound());
    mvc.perform(get("/r/unknown/settings/mcp/tools")).andExpect(status().isNotFound());
    verifyNoInteractions(mcp);
    mvc.perform(post(APP_SAVE)).andExpect(status().isForbidden());
    mvc.perform(post(CODEX_SAVE)).andExpect(status().isForbidden());
    mvc.perform(post(BOARD_SETTINGS)).andExpect(status().isForbidden());
    mvc.perform(post(BOARD_SETTINGS + "/notifications/publishing"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/r/unknown/settings")).andExpect(status().isNotFound());
  }

  private static MockHttpServletRequestBuilder submit(MvcResult page, String path) {
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession(false);
    final String token = (String) page.getModelAndView().getModel().get("settingsToken");
    return post(path).session(session).param("settingsToken", token);
  }

  private static String checkoutPathMarkup(Path checkout) throws IOException {
    return "<code class=\"runtime-path\">" + HtmlUtils.htmlEscape(checkout.toRealPath().toString())
        + "</code>";
  }

  private static BoardBaseDbo registerBoard() throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("team", "Team board",
        "git@example.test:team/board.git", null);
    final Path checkout = Files.createDirectories(runtime.resolve("boards/team/checkout"));
    Files.createDirectories(checkout.resolveSibling("board"));
    Files.writeString(checkout.getParent().resolve("settings.yml"), """
        id: team
        name: Team board
        gitPath: git@example.test:team/board.git
        """);
    return board;
  }
}

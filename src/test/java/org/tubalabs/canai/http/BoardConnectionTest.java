package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("automated-integration")
@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
class BoardConnectionTest {
  @TempDir
  static Path runtime;

  @MockitoBean
  GitCheckout git;

  @MockitoBean
  StartupChecks startup;

  @MockitoBean
  GitHubApp githubApp;

  @DynamicPropertySource
  static void useTemporaryRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex").toString());
  }

  @Test
  void metricsExcludeClientAddressesAndLiveReadings(
      @Autowired MockMvc mvc) throws Exception {
    mvc.perform(get("/app.css").header("X-Forwarded-For", "192.0.2.10").with(request -> {
      request.setRemoteAddr("2001:db8::1");
      return request;
    })).andExpect(status().isOk());
    mvc.perform(get("/metrics/snapshot")).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.uptimeSeconds").doesNotExist())
        .andExpect(jsonPath("$.clients").doesNotExist())
        .andExpect(jsonPath("$.samples").doesNotExist())
        .andExpect(jsonPath("$.at").isNumber())
        .andExpect(jsonPath("$.resources.resolutionMs").value(60_000))
        .andExpect(jsonPath("$.tokens.trend").isEmpty());
    mvc.perform(get("/metrics/snapshot").param("range", "unknown"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void connectsTheFirstBoardAndShowsNavigation(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards) throws Exception {
    when(startup.ready()).thenReturn(true);
    when(githubApp.configured()).thenReturn(true);
    final String gitUrl = "git@github.com:team/board.git";
    final GitHubRepository repository = new GitHubRepository("team", "board");
    final GitHubInstallationToken access = new GitHubInstallationToken(321, "fixture-app-token");
    when(githubApp.authorize(repository)).thenReturn(access);
    doAnswer(call -> {
      call.getArgument(3, ProgressReporter.class).update(OptionalInt.of(42), "Receiving objects");
      Files.createDirectories(call.getArgument(2, Path.class).resolve(".git"));
      return null;
    }).when(git).cloneRepository(eq(repository), eq(access), any(Path.class), any());
    doAnswer(call -> Files.createDirectory(call.getArgument(1, Path.class)))
        .when(git).createBoard(any(), any(), any(), any());
    final String home = mvc.perform(get("/"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"/boards/new\">Setup first board")))
        .andExpect(content().string(not(containsString("board-poll.js"))))
        .andExpect(content().string(not(containsString("id=\"ticket-tooltip-toggle\""))))
        .andExpect(content().string(not(containsString("class=\"board-tabs\""))))
        .andReturn().getResponse().getContentAsString();
    assertThat(home).containsSubsequence("href=\"/canai-mark.svg\"", "src=\"/theme.js\"",
        "href=\"/app.css\"", "<a class=\"brand\" href=\"/\">Canai</a>",
        "href=\"/metrics\"", "aria-label=\"Metrics\"", "<svg", "</a>",
        "id=\"theme-toggle\"", "aria-label=\"Dark theme\"", "<svg", "</button>",
        "aria-label=\"Usage\"", "<svg", "</button>",
        "href=\"/settings\"", "aria-label=\"App settings\"", "<svg", "</a>")
        .doesNotContain(">App settings</a>", ">Usage</button>");
    final String metrics = mvc.perform(get("/metrics")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(metrics).contains("Machine resources", "data-url=\"/metrics/snapshot\"",
        "Canai tokens", "src=\"/metrics.js\"")
        .containsSubsequence("Refresh", "Current hour", "7D", "1Y", "Custom", "From (UTC)")
        .doesNotContain("App uptime", "IP address", "tokens/min", "/restart.js",
            "/metrics/samples");
    final MvcResult page = mvc.perform(get("/boards/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Git clone URL")))
        .andExpect(content().string(containsString("src=\"/board-connection.js\"")))
        .andExpect(content().string(containsString("id=\"connection-stage\"")))
        .andExpect(content().string(containsString("GitHub App")))
        .andExpect(content().string(containsString("Grant access on GitHub")))
        .andExpect(content().string(not(containsString("name=\"folder\""))))
        .andExpect(content().string(not(containsString("name=\"sshKey\""))))
        .andReturn();
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession(false);
    final String token = (String) page.getModelAndView().getModel().get("connectionToken");

    final String html = page.getResponse().getContentAsString();
    assertThat(html).contains("Trust this repository in Codex", "Hooks can execute commands",
        "idle pooled checkouts", "Canai-managed MCP access works without project trust");
    assertThat(html.substring(html.indexOf("id=\"trust-codex\"")).split(">", 2)[0])
        .doesNotContain("checked");
    final Path config = Files.createDirectories(runtime.resolve("codex")).resolve("config.toml");
    final String before = "[projects.'existing']\ntrust_level = 'trusted'\n";
    Files.writeString(config, before);
    mvc.perform(post("/boards")
            .session(session)
            .param("connectionToken", token)
            .param("name", "Team board")
            .param("folder", "ignored")
            .param("sshKey", "ignored")
            .param("gitPath", gitUrl))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/r/team-board/setup"));
    assertThat(Files.readString(config)).isEqualTo(before);
    final BoardBaseDbo connected = boards.find("team-board").orElseThrow();
    assertThat(boards.remote(connected).token()).contains(access);
    verify(githubApp, never()).authorizePublication(any());
    final GitHubInstallationToken write = new GitHubInstallationToken(321, "fixture-write");
    when(githubApp.authorizePublication(repository)).thenReturn(write);
    assertThat(boards.publicationRemote(connected).token()).contains(write);
    assertThat(Files.readString(runtime.resolve("boards/team-board/settings.yml")))
        .contains("localFolder: \"boards/team-board/checkout\"", "githubInstallationId: 321")
        .doesNotContain("fixture-app-token", "fixture-write", "sshKey");
    assertThat(runtime.resolve("boards/team-board/checkout/.git")).isDirectory();
    mvc.perform(get("/r/team-board/"))
        .andExpect(content().string(containsString("data-board-id=\"team-board\"")))
        .andExpect(content().string(containsString(
            "href=\"jetbrains://open/project?git_url="
                + "https%3A%2F%2Fgithub.com%2Fteam%2Fboard.git\"")))
        .andExpect(content().string(containsString("src=\"/board-poll.js\"")))
        .andExpect(content().string(containsString("id=\"ticket-tooltip-toggle\"")))
        .andExpect(content().string(containsString("Enable sounds")))
        .andExpect(content().string(containsString("name=\"investigation_answer\"")))
        .andExpect(content().string(containsString("name=\"ticket_goes_need_input\"")))
        .andExpect(content().string(containsString("name=\"ticket_goes_manual_test\"")))
        .andExpect(content().string(containsString("name=\"deploy_now\"")))
        .andExpect(content().string(containsString("/r/team-board/settings/notifications#board-sounds")))
        .andExpect(content().string(containsString("id=\"board-poll-warning\"")))
        .andExpect(content().string(containsString("No tickets running")))
        .andExpect(content().string(containsString(
            "aria-current=\"page\"><span class=\"board-name\">Team board")))
        .andExpect(content().string(containsString("aria-label=\"Add board\"")))
        .andExpect(content().string(containsString("popovertarget=\"board-tab-actions\"")))
        .andExpect(content().string(containsString("Hide or show boards")))
        .andExpect(content().string(containsString("Change board order")));

    final String stream = mvc.perform(post("/boards").session(session)
            .param("connectionToken", token).param("progress", "true")
            .param("trustCodex", "true").param("name", "Review").param("gitPath", gitUrl)
            .accept(MediaType.APPLICATION_NDJSON))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_NDJSON))
        .andReturn().getResponse().getContentAsString();
    assertThat(stream).containsSubsequence("Checking board details", "Checking GitHub App access",
            "Cloning the source repository", "\"progress\":42", "Receiving objects",
            "Preparing board history", "Saving the board", "\"type\":\"result\"",
            "\"path\":\"/r/review/setup\"")
        .doesNotContain(gitUrl, "fixture-app-token", token, ".connecting-");
    assertThat(boards.find("review")).isPresent();
    assertThat(Files.readString(config)).startsWith(before).contains("review", "checkout",
        "trust_level = \"trusted\"").doesNotContain("team-board");
    mvc.perform(get("/r/team-board/"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(
            "aria-current=\"page\"><span class=\"board-name\">Team board")))
        .andExpect(content().string(containsString("href=\"/r/review/\"")))
        .andExpect(content().string(containsString("aria-label=\"Actions for Review\"")))
        .andExpect(content().string(containsString("popovertarget=\"actions-review\"")))
        .andExpect(content().string(containsString("href=\"/r/review/investigations/new\"")))
        .andExpect(content().string(containsString("href=\"/r/review/tickets/new\"")))
        .andExpect(content().string(containsString("href=\"/r/review/settings\"")))
        .andExpect(content().string(containsString("href=\"/r/review/dashboard\"")))
        .andExpect(content().string(containsString("href=\"/r/team-board/settings\"")))
        .andExpect(content().string(containsString(
            "title=\"" + repository.cloneUrl() + "\">Board settings</a>")))
        .andExpect(content().string(not(containsString("Git repository"))))
        .andExpect(content().string(not(containsString("Local folder"))))
        .andExpect(content().string(not(containsString("boards/team-board/checkout"))))
        .andExpect(content().string(not(containsString("<h1>Team board</h1>"))));
    mvc.perform(get("/settings"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"/r/team-board/\"")))
        .andExpect(content().string(containsString("href=\"/r/review/\"")));
  }

  @Test
  void opensGitHubAccessAndKeepsTheFormAfterAccessIsDenied(@Autowired MockMvc mvc)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    when(githubApp.configured()).thenReturn(true);
    final String gitUrl = "https://github.com/team/board.git";
    final GitHubRepository repository = new GitHubRepository("team", "board");
    final String settings = "https://github.com/organizations/team/settings/installations/321";
    when(githubApp.authorize(repository)).thenThrow(new GitHubRepositoryAccessException(
        "Check the clone URL or grant the GitHub App access to this repository."));
    when(githubApp.accessPage(Optional.of(repository))).thenReturn(URI.create(settings));
    final MvcResult page = mvc.perform(get("/boards/new")).andExpect(status().isOk()).andReturn();
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession(false);
    final String token = (String) page.getModelAndView().getModel().get("connectionToken");

    mvc.perform(post("/boards").session(session).param("connectionToken", token)
            .param("name", "Private board").param("gitPath", gitUrl))
        .andExpect(status().isForbidden())
        .andExpect(content().string(containsString("value=\"Private board\"")))
        .andExpect(content().string(containsString("value=\"" + gitUrl + "\"")))
        .andExpect(content().string(containsString("Check the clone URL")))
        .andExpect(content().string(containsString("href=\"/boards/github-access?gitPath=")))
        .andExpect(content().string(containsString("Grant access on GitHub")));
    final String failure = mvc.perform(post("/boards").session(session)
            .param("connectionToken", token).param("progress", "true")
            .param("name", "Private board").param("gitPath", gitUrl)
            .accept(MediaType.APPLICATION_NDJSON))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_NDJSON))
        .andReturn().getResponse().getContentAsString();
    assertThat(failure).containsSubsequence("Checking GitHub App access", "\"type\":\"error\"",
            "grant the GitHub App access")
        .doesNotContain("\"result\"", "Cloning the source repository", token, gitUrl);
    verifyNoInteractions(git);

    mvc.perform(get("/boards/github-access").param("gitPath", gitUrl))
        .andExpect(status().isFound())
        .andExpect(redirectedUrl(settings));
  }

  @Test
  void rejectsInvalidFieldsBeforeConnecting(@Autowired MockMvc mvc) throws Exception {
    when(startup.ready()).thenReturn(true);
    final MvcResult page = mvc.perform(get("/boards/new")).andExpect(status().isOk()).andReturn();
    final MockHttpSession session = (MockHttpSession) page.getRequest().getSession(false);
    final String token = (String) page.getModelAndView().getModel().get("connectionToken");

    mvc.perform(post("/boards").session(session).param("connectionToken", token)
            .param("name", "Team/board").param("gitPath", "https://github.com/team/board.git"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("board-name-help board-name-error")));
    mvc.perform(post("/boards").session(session).param("connectionToken", token)
            .param("name", "Validation board").param("gitPath", "https://github.com/team"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("board-git-help board-git-error")))
        .andExpect(content().string(containsString("Enter a GitHub repository URL")));
    final String unsafe = "https://user:private-value@example.invalid/team/board.git";
    mvc.perform(post("/boards").session(session).param("connectionToken", token)
            .param("name", "Validation board").param("gitPath", unsafe))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(not(containsString("private-value"))));
    for (final String field : Set.of("name", "gitPath")) {
      final String events = mvc.perform(post("/boards").session(session)
              .param("connectionToken", token).param("progress", "true")
              .param("name", field.equals("name") ? "Team/board" : "Validation board")
              .param("gitPath", unsafe).accept(MediaType.APPLICATION_NDJSON))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      assertThat(events).contains("\"type\":\"error\"", "\"field\":\"" + field + "\"")
          .doesNotContain(token, "private-value");
    }
    verifyNoInteractions(git);
    verify(githubApp, never()).authorize(any());
  }

  @Test
  void requiresTheBoardFormSession(@Autowired MockMvc mvc) throws Exception {
    mvc.perform(post("/boards").param("connectionToken", "absent"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/boards").param("connectionToken", "absent").param("progress", "true")
            .accept(MediaType.APPLICATION_NDJSON))
        .andExpect(status().isForbidden());
    verifyNoInteractions(git);
  }
}

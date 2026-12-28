package org.tubalabs.canai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.embedded.jetty.JettyWebServer;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.stereotype.Controller;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.util.HtmlUtils;
import org.tubalabs.canai.app.restart.StandaloneShutdown;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.path.PathTool;
import org.tubalabs.canai.integration.path.PathToolManager;

@Tag("automated-integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "canai.engine.enabled=true")
@AutoConfigureMockMvc
@Import(CanaiApplicationTest.BrokenPage.class)
class CanaiApplicationTest {
  @TempDir
  static Path home;

  @MockitoSpyBean
  PathToolManager tools;

  @MockitoSpyBean
  CodexHarness harness;

  @DynamicPropertySource
  static void useTemporaryHome(DynamicPropertyRegistry properties) {
    properties.add("user.home", home::toString);
    properties.add("CODEX_HOME", () -> home.resolve("codex").toString());
    properties.add("CANAI_RUNTIME_DIR", () -> "");
  }

  @Test
  void startsJettyOnAnEphemeralPort(@Autowired ServletWebServerApplicationContext context) {
    assertThat(context.getBeansOfType(StandaloneShutdown.class)).hasSize(1);
    final WebServer server = context.getWebServer();
    assertThat(server).isInstanceOf(JettyWebServer.class);
    assertThat(server.getPort()).isPositive();
  }

  @TestComponent
  @Controller
  static class BrokenPage {
    @RequestMapping("/r/fixture/broken")
    String render() {
      return "broken-page";
    }
  }

  @Test
  void replacesEvenALateTemplateFailureWithACompletePage(@Autowired TestRestTemplate client) {
    final HttpHeaders headers = new HttpHeaders();
    headers.setAccept(List.of(MediaType.TEXT_HTML));
    final HttpEntity<Void> request = new HttpEntity<>(headers);
    final ResponseEntity<String> page = client.exchange("/r/fixture/broken?draft=private-value",
        HttpMethod.GET, request, String.class);
    assertThat(page.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(page.getBody()).contains("Canai couldn’t load this page", "HTTP 500",
        "Try again", "href=\"/r/fixture/\"", "</html>")
        .doesNotContain("partial content", "private-value", "broken-page", "Exception");
    final ResponseEntity<String> write = client.exchange("/r/fixture/broken",
        HttpMethod.POST, request, String.class);
    assertThat(write.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(write.getBody()).contains("before submitting again").doesNotContain("Try again");
  }

  @Test
  void showsMissingPagesAsHtmlOnlyForBrowsers(@Autowired TestRestTemplate client) {
    final HttpHeaders headers = new HttpHeaders();
    headers.setAccept(List.of(MediaType.TEXT_HTML));
    final ResponseEntity<String> page = client.exchange("/missing-page", HttpMethod.GET,
        new HttpEntity<>(headers), String.class);
    assertThat(page.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(page.getBody()).contains("Page not found", "HTTP 404", "All boards")
        .doesNotContain("Try again");
    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
    final ResponseEntity<String> api = client.exchange("/missing-page", HttpMethod.GET,
        new HttpEntity<>(headers), String.class);
    assertThat(api.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(api.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    assertThat(api.getBody()).contains("\"status\":404").doesNotContain("<html");
  }

  @Test
  void displayLoaderCoversEveryTicketDocument(@Autowired TicketDocuments documents,
      @Autowired List<TicketDocument<?>> declared) {
    // TicketLoader reads legacy and current interview headers separately.
    assertThat(declared).filteredOn(document -> !document.equals(documents.interviewRounds()))
        .containsExactlyInAnyOrderElementsOf(documents.children());
  }

  @Test
  void registersTheTicketEngineSchedule(@Autowired ScheduledTaskHolder schedule) {
    assertThat(schedule.getScheduledTasks()).extracting(Object::toString).containsExactlyInAnyOrder(
        "org.tubalabs.canai.app.ticket.execution.BoardTicketEngine.poll",
        "org.tubalabs.canai.app.jobs.CompatibilitySchedule.dispatch",
        "org.tubalabs.canai.app.usage.UsageMaintenance.schedule",
        "org.tubalabs.canai.app.notification.delivery.NotificationSchedule.poll",
        "org.tubalabs.canai.app.notification.problems.ProblemSchedule.poll",
        "org.tubalabs.canai.app.report.ReportSchedule.publish",
        "org.tubalabs.canai.app.board.data.BoardTicketMaintenance.dispatch",
        "org.tubalabs.canai.app.codebase.CodebaseSchedule.poll",
        "org.tubalabs.canai.app.codebase.LensSession.expire",
        "org.tubalabs.canai.http.BoardOverviewCache.refresh",
        "org.tubalabs.canai.app.board.data.BoardSynchronization.poll");
  }

  @Test
  void injectsYamlAlongsideTheDefaultJsonMapper(
      @Autowired ObjectMapper json,
      @Autowired @Qualifier("yamlMapper") YAMLMapper yaml) throws JsonProcessingException {
    final Map<String, Boolean> values = Map.of("enabled", true);
    assertThat(json.writeValueAsString(values)).isEqualTo("{\"enabled\":true}");
    assertThat(yaml.writeValueAsString(values)).isEqualTo("enabled: true\n");
  }

  @Test
  void discoversPathTools() {
    assertThat(tools.getSupportedTools()).extracting(PathTool::name)
        .doesNotHaveDuplicates()
        .contains("git", "ssh", "ssh-keygen", "codex", "claude", "gemini", "copilot", "opencode",
            "cursor-agent", "java", "javac", "mvn", "gradle", "node", "npm", "pnpm", "python",
            "python3", "uv", "go", "dotnet", "cargo", "gcc", "docker", "kubectl", "rg", "jq",
            "curl", "ffmpeg", "ffprobe", "bash", "pwsh", "tar", "blender");
    assertThat(tools.getSupportedTools()).filteredOn(PathTool::isCritical)
        .extracting(PathTool::name).containsExactly("git");
  }

  private record Tool(String name, boolean isCritical, boolean isAvailable) implements PathTool {
  }

  private void installed(boolean git, boolean codex) {
    doReturn(List.of(new Tool("git", true, git), new Tool("codex", false, codex),
        new Tool("mvn", false, false))).when(tools).getSupportedTools();
    doReturn(codex).when(harness).enabled();
  }

  @Test
  void opensFirstBoardSetupWithDefaultRuntimeDirectory(@Autowired MockMvc mvc) throws Exception {
    installed(true, true);
    final Path runtimeDirectory = home.resolve(".canai");
    final String displayedPath = HtmlUtils.htmlEscape(runtimeDirectory.toString());
    assertThat(runtimeDirectory).isDirectory();
    mvc.perform(get("/"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Set runtime folder"))))
        .andExpect(content().string(containsString("Setup first board")))
        .andExpect(content().string(not(containsString("data-stage="))));
    mvc.perform(get("/settings"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(displayedPath)))
        .andExpect(content().string(containsString("Canai logs")))
        .andExpect(content().string(containsString(">Console</span>")))
        .andExpect(content().string(containsString("Harness run logs")))
        .andExpect(content().string(containsString(
            HtmlUtils.htmlEscape(runtimeDirectory.resolve("runs").toString()))))
        .andExpect(content().string(containsString("CANAI_RUNTIME_DIR")))
        .andExpect(content().string(containsString("Development tools")))
        .andExpect(content().string(containsString("<code>mvn</code>")))
        .andExpect(content().string(containsString("<code>codex</code>")))
        .andExpect(content().string(containsString("available ·")));
    mvc.perform(post("/settings")).andExpect(status().isMethodNotAllowed());
  }

  @Test
  void showsSetupUntilGitAndAHarnessAreAvailable(@Autowired MockMvc mvc) throws Exception {
    installed(false, true);
    mvc.perform(get("/")).andExpect(redirectedUrl("/setup"));
    mvc.perform(get("/boards/new")).andExpect(redirectedUrl("/setup"));
    mvc.perform(get("/setup"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Install <code>git</code>")))
        .andExpect(content().string(containsString("OpenAI Codex")))
        .andExpect(content().string(containsString("Check again")));

    installed(true, false);
    mvc.perform(get("/")).andExpect(redirectedUrl("/setup"));
    mvc.perform(get("/r/team/")).andExpect(redirectedUrl("/setup"));
    mvc.perform(get("/setup"))
        .andExpect(content().string(containsString("href=\"/settings#harnesses\"")));
    mvc.perform(get("/settings")).andExpect(status().isOk());

    installed(true, true);
    mvc.perform(get("/setup"))
        .andExpect(content().string(containsString("Open board")));
    mvc.perform(get("/")).andExpect(status().isOk());
  }

  @Test
  void reportsBlockedBoardStorageAndRecoversAfterRepair(@Autowired MockMvc mvc) throws Exception {
    installed(true, true);
    final Path boardStorage = home.resolve(".canai/boards");
    Files.delete(boardStorage);
    Files.createFile(boardStorage);
    try {
      mvc.perform(get("/")).andExpect(redirectedUrl("/setup"));
      mvc.perform(get("/setup"))
          .andExpect(status().isOk())
          .andExpect(content().string(containsString("Unavailable")))
          .andExpect(content().string(containsString("Check pending")))
          .andExpect(content().string(containsString("CANAI_RUNTIME_DIR")));
    } finally {
      Files.delete(boardStorage);
    }
    mvc.perform(get("/")).andExpect(status().isOk());
    assertThat(boardStorage).isDirectory();
  }

  @Test
  void showsInstalledHarnessQuotaInUsageTooltip(@Autowired MockMvc mvc) throws Exception {
    installed(true, true);
    doReturn(List.of(new HarnessQuota.Percent("5h", new BigDecimal("42.5")),
        new HarnessQuota.Tokens("", 12345))).when(harness).remainingQuota();
    final String html = mvc.perform(get("/markdown")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final String quota = "data-quota-url=\"/harnesses/codex/quota?details=true\"";
    assertThat(html).containsSubsequence("aria-label=\"Usage\"",
        "aria-describedby=\"usage-details\"", "id=\"usage-details\" role=\"tooltip\"",
        quota, "OpenAI Codex", "data-remaining", "aria-label=\"App settings\"");
    mvc.perform(get("/harnesses/codex/quota")).andExpect(status().isOk())
        .andExpect(content().string("5h 42.5% left · 12,345 tokens left"));
    mvc.perform(get("/harnesses/codex/quota?details=true")).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.label").value("42.5% left"))
        .andExpect(jsonPath("$.tooltip").value("OpenAI Codex\n5h 42.5% left\n12,345 tokens left"));

    installed(true, false);
    mvc.perform(get("/markdown")).andExpect(content().string(not(containsString(quota))));
    mvc.perform(get("/harnesses/codex/quota")).andExpect(status().isNotFound());
    mvc.perform(get("/harnesses/codex/quota?details=true")).andExpect(status().isNotFound());
  }

  @Test
  void opensTheMarkdownEditorAndRendersPreviewRequests(@Autowired MockMvc mvc) throws Exception {
    installed(true, true);
    mvc.perform(get("/markdown"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Markdown source")))
        .andExpect(content().string(containsString("<h1>Ticket notes</h1>")));
    mvc.perform(post("/markdown/preview").contentType(MediaType.TEXT_PLAIN).content("**Example**"))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
        .andExpect(content().string(containsString("<strong>Example</strong>")));
  }
}

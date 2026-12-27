package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.HtmlUtils;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.app.ticket.execution.SubtaskCommand;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;
import org.tubalabs.canai.app.usage.tests.TestRanking;
import org.tubalabs.canai.app.usage.tests.TestRanking.Row;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.GitCheckout;

@Tag("automated-integration")
@SpringBootTest(properties = "canai.engine.enabled=false")
@AutoConfigureMockMvc
class BoardMcpDrainTest {
  private static final String PATH = "/mcp/boards/team-1";
  private static final String SETTINGS = "/r/team-1/settings";
  private static final String ACQUIRE = "acquire_resource_lease";
  private static final String RELEASE = "release_resource_lease";
  private static final ObjectMapper JSON = new ObjectMapper();
  private BoardBaseDbo board;

  @MockitoBean
  GitCheckout git;

  @MockitoSpyBean
  YamlSettingsStore yaml;

  @MockitoSpyBean
  TestingOperations testing;

  @TempDir
  static Path runtime;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @BeforeEach
  void listenDuringDrain(@Autowired WorkDrain drain, @Autowired BoardMcpAccess access,
      @Autowired BoardBaseService boards) throws Exception {
    final Path registration = Files.createDirectories(runtime.resolve("boards/team-1"));
    Files.createDirectories(registration.resolve("board"));
    Files.createDirectories(registration.resolve("checkout"));
    Files.writeString(registration.resolve("settings.yml"), """
        id: team-1
        name: Team
        gitPath: fixture
        """);
    board = boards.find("team-1").orElseThrow();
    final WebServerInitializedEvent started = mock(WebServerInitializedEvent.class);
    final WebServer listener = mock(WebServer.class);
    when(started.getWebServer()).thenReturn(listener);
    when(listener.getPort()).thenReturn(8081);
    access.listening(started);
    drain.drain();
  }

  @Test
  void servesAuthenticatedMcpThroughShutdownButRejectsWrites(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access) throws Exception {
    try (final McpConnection connection = access.connect(board, Optional.empty()).orElseThrow()) {
      final String header = "Bearer " + connection.token();
      mvc.perform(request("initialize", """
          {"protocolVersion":"2025-06-18","capabilities":{},
           "clientInfo":{"name":"fixture","version":"1"}}
          """).header("Authorization", header)).andExpect(status().isOk())
          .andExpect(jsonPath("$.result.serverInfo").exists());
      mvc.perform(request("tools/list", "{}").header("Authorization", header))
          .andExpect(status().isOk()).andExpect(jsonPath("$.result.tools").isArray());
    }
    mvc.perform(request("tools/list", "{}")).andExpect(status().isUnauthorized());
    mvc.perform(post("/r/team-1/tickets")).andExpect(status().isServiceUnavailable());
    mvc.perform(post(PATH + "/edit")).andExpect(status().isServiceUnavailable());
    mvc.perform(put(PATH)).andExpect(status().isServiceUnavailable());
  }

  @ParameterizedTest
  @ValueSource(strings = {"complete", "no_change"})
  void sequentialCheckpointUsesTheBoundExchange(String action, @Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access) throws Exception {
    final UUID exchange = UUID.randomUUID();
    final SubtaskImage image = new SubtaskImage("media-1.png", UUID.randomUUID(), "Board");
    doReturn(Optional.of("CONTINUE")).when(testing).subtask(board, exchange,
        new SubtaskCommand(action, 111, 112, "Unit checks passed", List.of(), List.of(image)));
    try (final McpConnection writer = access.connectWrite(board, Optional.empty(),
        exchange, Duration.ofMinutes(1), true).orElseThrow()) {
      final JsonNode result = call(mvc, writer.token(), "refresh_testing", Map.of("subtask",
          Map.of("action", action, "sequence", 111, "item", 112,
              "evidence", "Unit checks passed", "images", List.of(image))));
      assertThat(result.at("/content/0/text").asText()).isEqualTo("CONTINUE");
    }
  }

  @Test
  void emptyRefreshIsRecoverableButBlockedRefreshIsAnError(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access) throws Exception {
    final UUID exchange = UUID.randomUUID();
    doReturn(Optional.of("NO_CHANGES Implement first."), Optional.of("BLOCKED Wrong branch."))
        .when(testing).invoke(board, exchange, Optional.empty(), Optional.empty(),
            List.of(), List.of());
    try (final McpConnection writer = access.connectWrite(board, Optional.empty(),
        exchange, Duration.ofMinutes(1), true).orElseThrow()) {
      final JsonNode result = call(mvc, writer.token(), "refresh_testing", Map.of());
      assertThat(result.path("isError").asBoolean()).isFalse();
      assertThat(result.at("/content/0/text").asText()).startsWith("NO_CHANGES");
      assertThat(call(mvc, writer.token(), "refresh_testing", Map.of())
          .path("isError").asBoolean()).isTrue();
    }
  }

  @Test
  void advertisesAndAcceptsNumberedTimingBatches(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access, @TempDir Path workspace) throws Exception {
    final String tool = "report_test_timings";
    final TicketPromptRequestDbo attempt = timingAttempt();
    try (final McpConnection connection = access.connectWorkspace(board, attempt, workspace,
        Duration.ofMinutes(1)).orElseThrow()) {
      final String token = connection.token();
      final JsonNode tools = JSON.readTree(mvc.perform(request("tools/list", "{}")
          .header("Authorization", "Bearer " + token))
          .andReturn().getResponse().getContentAsByteArray()).at("/result/tools");
      final JsonNode definition = tools.valueStream()
          .filter(entry -> tool.equals(entry.path("name").asText())).findFirst().orElseThrow();
      assertThat(definition.path("description").asText().replaceAll("\\s+", " "))
          .contains("action=\"begin\" immediately before", "run=1", "increment per invocation",
              "same run and batch for delivery retries", "even on failure", "action=\"surefire\"",
              "fresh Surefire XML from this run only", "Never transcribe", "action=\"cases\"",
              "qualified suite and method IDs without arguments", "100 cases", "batch=1",
              "more=true on all but the last", "fast passes", "measured zero", "timed failures",
              "Omit skipped, reused and untimed tests");
      assertThat(definition.at("/inputSchema/properties/cases/maxItems").asInt()).isEqualTo(100);
      final List<Map<String, Object>> cases = IntStream.range(0, 100).mapToObj(index ->
          Map.<String, Object>of("suite", "demo.Cache", "test", "load" + index,
              "seconds", 0, "outcome", "passed")).toList();
      assertThat(call(mvc, token, tool, Map.of("action", "begin", "run", 1))
          .at("/content/0/text").asText()).isEqualTo("STARTED");
      final Map<String, Object> first = Map.of("action", "cases", "run", 1, "batch", 1,
          "more", true, "cases", cases);
      assertThat(call(mvc, token, tool, first).at("/content/0/text").asText())
          .isEqualTo("NEXT_BATCH 2");
      final Map<String, Object> failure = Map.of("suite", "demo.Cache", "test", "miss",
          "seconds", 0.001, "outcome", "failed");
      assertThat(call(mvc, token, tool, Map.of("action", "cases", "run", 1, "batch", 2,
          "cases", List.of(failure))).at("/content/0/text").asText()).isEqualTo("MEASURED 101");
      final TestRanking ranking = new TestRanking();
      ranking.read(runtime.resolve("board-usage").resolve(board.id()), attempt.id());
      assertThat(ranking.partial).isFalse();
      assertThat(ranking.rows()).hasSize(101).contains(new Row("demo.Cache#miss", 1, 1, 1, 1));
    }
  }

  private TicketPromptRequestDbo timingAttempt() {
    return new TicketPromptRequestDbo(
        new TicketId("CA-261222-ABC234"), UUID.randomUUID(), PromptType.IMPLEMENTATION,
        "## Final reply (implementation-v15)\n{}", new EngineChoice("fixture", null, null),
        OffsetDateTime.now(), Optional.empty());
  }

  @Test
  void importsFreshCaseTimesOnTheManagedConnectionWithoutGoalEvidence(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access, @TempDir Path workspace) throws Exception {
    final String tool = "report_test_timings";
    final TicketPromptRequestDbo attempt = timingAttempt();
    try (final McpConnection connection = access.connectWorkspace(board, attempt, workspace,
        Duration.ofMinutes(1)).orElseThrow()) {
      final String list = mvc.perform(request("tools/list", "{}")
          .header("Authorization", "Bearer " + connection.token()))
          .andReturn().getResponse().getContentAsString();
      assertThat(list).contains(ACQUIRE, RELEASE, "report_test_timings")
          .doesNotContain("refresh_testing", "publish_testing", "stage_knowledge",
              "generate_attachment", "edit_backlog_ticket", "submit_ticket_batch");
    }
    final Path folder = Files.createDirectories(workspace.resolve("target/surefire-reports"));
    final String xml = """
        <testsuite name="demo.Cache" time="45">
          <testcase classname="demo.Cache" name="fast" time="0.001"/>
          <testcase classname="demo.Cache" name="slow(secret)[1]" time="2.25">
            <failure>private output</failure>
          </testcase>
          <testcase name="ignored" time="7"><skipped/></testcase>
          <testcase name="unknown"/>
        </testsuite>
        """;
    final Path stale = Files.writeString(folder.resolve("TEST-old.xml"), xml);
    Files.setLastModifiedTime(stale, FileTime.fromMillis(0));
    final Map<String, Object> begin = Map.of("action", "begin", "run", 1);
    final Map<String, Object> finish = Map.of("action", "surefire", "run", 1);
    try (final McpConnection connection = access.connectWorkspace(board, attempt, workspace,
        Duration.ofMinutes(1)).orElseThrow()) {
      final String token = connection.token();
      assertThat(call(mvc, access.issue(board.id()), tool, begin).toString())
          .contains("NOT_AUTHORIZED");
      assertThat(call(mvc, token, tool, begin).toString()).contains("STARTED");
      final Path fresh = Files.writeString(folder.resolve("TEST-new.xml"), xml);
      assertThat(call(mvc, token, tool, finish).toString()).contains("MEASURED 2 PARTIAL");
      assertThat(call(mvc, token, tool, finish).toString()).contains("MEASURED 2 PARTIAL");
      final Path usage = runtime.resolve("board-usage").resolve(board.id());
      final TestRanking first = new TestRanking();
      first.read(usage, attempt.id());
      assertThat(first.rows()).containsExactly(new Row("demo.Cache#slow", 1, 2250, 2250, 2250),
          new Row("demo.Cache#fast", 1, 1, 1, 1));
      assertThat(Files.readString(usage.resolve("tests").resolve(attempt.id().toString())
          .resolve("1-cases.json"))).doesNotContain("secret", "private", "ignored", "unknown");
      call(mvc, token, tool, Map.of("action", "begin", "run", 2));
      Files.writeString(fresh, xml);
      call(mvc, token, tool, Map.of("action", "surefire", "run", 2));
      final TestRanking both = new TestRanking();
      both.read(usage, attempt.id());
      assertThat(both.rows()).containsExactly(new Row("demo.Cache#slow", 2, 2250, 2250, 4500),
          new Row("demo.Cache#fast", 2, 1, 1, 2));
    }
  }

  @Test
  void testingRequiresALiveImplementation(@Autowired MockMvc mvc, @Autowired BoardMcpAccess access)
      throws Exception {
    try (final McpConnection writer = access.connectWrite(board, Optional.empty(),
        UUID.randomUUID(), Duration.ofMinutes(1), true).orElseThrow();
         final McpConnection other = access.connectWrite(board, Optional.empty(), UUID.randomUUID(),
             Duration.ofMinutes(1)).orElseThrow()) {
      mvc.perform(request("tools/list", "{}").header("Authorization", "Bearer " + writer.token()))
          .andExpect(jsonPath("$.result.tools", hasSize(18)))
          .andExpect(jsonPath("$.result.tools[*].name", hasItems("refresh_testing",
              "publish_testing")));
      assertThat(call(mvc, other.token(), "refresh_testing", Map.of()).toString())
          .contains("NOT_AUTHORIZED");
      assertThat(call(mvc, writer.token(), "refresh_testing", Map.of()).toString())
          .contains("RUN_CLOSED");
      assertThat(call(mvc, writer.token(), "publish_testing", Map.of("source", "a".repeat(40),
          "target", "b".repeat(40), "reviewedFiles", List.of(), "goalResults", List.of(
              Map.of("goalId", UUID.randomUUID().toString(), "verdict", "PASSED",
                  "comment", "Opened settings", "observed", "Region visible")))).toString())
          .contains("RUN_CLOSED");
      assertThat(call(mvc, writer.token(), "publish_testing", Map.of("source", "a".repeat(40),
          "target", "b".repeat(40), "reviewedFiles", List.of(), "branch", "main"))
          .path("isError").asBoolean()).isTrue();
    }
  }

  @Test
  void measuresOnlyAuthenticatedInvocationsAndShowsTheSameDefinitionsInSettings(
      @Autowired MockMvc mvc, @Autowired BoardMcpAccess access) throws Exception {
    final JsonNode before = catalog(mvc);
    assertThat(before.path("totalTools").asInt()).isEqualTo(20);
    assertThat(before.path("trackingStarted").asText()).isNotBlank();
    assertThat(before.path("tools")).hasSize(20);
    final String external = access.issue(board.id());
    try (final McpConnection reader = access.connect(board, Optional.empty()).orElseThrow()) {
      mvc.perform(request("initialize", """
          {"protocolVersion":"2025-06-18","capabilities":{},
           "clientInfo":{"name":"fixture","version":"1"}}
          """).header("Authorization", "Bearer " + external)).andExpect(status().isOk());
      mvc.perform(request("tools/list", "{}").header("Authorization", "Bearer " + external))
          .andExpect(jsonPath("$.result.tools", hasSize(14)))
          .andExpect(jsonPath("$.result.tools[*].name", hasItems("get_knowledge_attachment")));
      mvc.perform(request("tools/call", "{\"name\":\"list_categories\",\"arguments\":{}}"))
          .andExpect(status().isUnauthorized());
      assertThat(call(mvc, reader.token(), "list_categories", Map.of()).path("isError")
          .asBoolean()).isFalse();
      assertThat(call(mvc, external, "list_categories", Map.of()).path("isError")
          .asBoolean()).isFalse();
      assertThat(call(mvc, external, "get_ticket", Map.of("id", "private-argument"))
          .toString()).contains("INVALID_INPUT");
      assertThat(call(mvc, reader.token(), "get_ticket", Map.of()).path("isError")
          .asBoolean()).isTrue();
      final String page = HtmlUtils.htmlUnescape(mvc.perform(get(SETTINGS))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
      assertThat(page).contains("id=\"codex-mcp\"", "Install MCP configuration", "Tool catalog",
          "href=\"" + SETTINGS + "/mcp/tools\"",
          "20 registered tools", "Approved investigation plans only", "Tracking started",
          "Investigation chats only, including private ticket chats",
          "Selected investigation references only", "Eligible managed runs only", "Unused",
          "First invocation", "Last success", "Last 7 days", "Last 30 days", "Managed agents",
          "Independent clients", "required", "optional", "integer");
      final JsonNode after = catalog(mvc);
      assertThat(after.path("totalCalls").asLong())
          .isEqualTo(before.path("totalCalls").asLong() + 4);
      assertThat(after.path("usedTools").asInt()).isEqualTo(before.path("usedTools").asInt() + 2);
      assertThat(catalog(mvc)).isEqualTo(after);
      for (final JsonNode tool : after.path("tools")) {
        final String name = tool.path("name").asText();
        assertThat(page).contains(name, tool.path("description").asText());
        assertThat(tool.path("eligibleManagedOnly").asBoolean())
            .isEqualTo(List.of(ACQUIRE, RELEASE, "report_test_timings", "inspect_creation",
                "read_investigation", "list_media").contains(name));
      }
      assertUsage(after);
      try (final Stream<Path> files = Files.walk(runtime.resolve("mcp-usage"))) {
        for (final Path file : files.filter(Files::isRegularFile).toList()) {
          assertThat(Files.readString(file)).doesNotContain(external, reader.token(), "Bearer",
              "private-argument", "INVALID_INPUT", "categories:", "arguments", "jsonrpc");
        }
      }
    }
  }

  private JsonNode catalog(MockMvc mvc) throws Exception {
    return JSON.readTree(mvc.perform(get(SETTINGS + "/mcp/tools")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsByteArray());
  }

  private void assertUsage(JsonNode catalog) {
    for (final JsonNode tool : catalog.path("tools")) {
      final String name = tool.path("name").asText();
      if (!List.of("get_ticket", "list_categories").contains(name)) {
        continue;
      }
      final boolean success = name.equals("list_categories");
      final JsonNode usage = tool.path("usage");
      assertThat(usage.path("calls").asInt()).isEqualTo(2);
      assertThat(usage.path("successes").asInt()).isEqualTo(success ? 2 : 0);
      assertThat(usage.path("failures").asInt()).isEqualTo(success ? 0 : 2);
      assertThat(usage.path("independent").asInt()).isOne();
      assertThat(usage.path("managed").asInt()).isOne();
      assertThat(usage.path("lastSevenDays").asInt()).isEqualTo(2);
      assertThat(usage.path("lastThirtyDays").asInt()).isEqualTo(2);
      assertThat(usage.hasNonNull("lastSuccess")).isEqualTo(success);
      assertThat(usage.hasNonNull("firstInvocation")).isTrue();
      assertThat(usage.hasNonNull("lastInvocation")).isTrue();
      if (!success) {
        assertThat(tool.at("/inputSchema/required/0").asText()).isEqualTo("id");
        assertThat(tool.at("/inputSchema/properties/id/type").asText()).isEqualTo("string");
      }
    }
  }

  @Test
  void storageFailurePreservesTheLeaseResult(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access) throws Exception {
    doThrow(new IOException("Read-only storage")).when(yaml).save(any(), any());
    try (final McpConnection writer = write(access)) {
      final JsonNode response = call(mvc, writer.token(), ACQUIRE, Map.of("reason", "test"));
      assertThat(response.at("/structuredContent/granted").asBoolean()).isTrue();
      final String lease = response.at("/structuredContent/leaseId").asText();
      assertThat(call(mvc, writer.token(), RELEASE, Map.of("leaseId", lease))
          .at("/structuredContent/released").asBoolean()).isTrue();
    }
  }

  @Test
  void servesReleaseDuringBlockedCallsAndTimesOutWithoutGranting(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access, @Autowired ResourceLeaseManager leases) throws Exception {
    final UUID exchange = UUID.randomUUID();
    final Map<String, String> reason = Map.of("reason", "test");
    try (final ExecutorService calls = Executors.newVirtualThreadPerTaskExecutor();
         final McpConnection holder = write(access);
         final McpConnection waiting = access.connectWrite(board, Optional.empty(), exchange,
             Duration.ofSeconds(10)).orElseThrow()) {
      final String held = call(mvc, holder.token(), ACQUIRE, reason)
          .at("/structuredContent/leaseId").asText();
      final Future<JsonNode> queued = calls.submit(() ->
          call(mvc, waiting.token(), ACQUIRE, reason));
      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
          .atMost(Duration.ofSeconds(2)).untilAsserted(() ->
              assertThat(leases.observePositions(board.id())).containsEntry(exchange, 1));
      try (final McpConnection brief = access.connectWrite(board, Optional.empty(),
          UUID.randomUUID(), Duration.ZERO).orElseThrow()) {
        assertThat(call(mvc, brief.token(), ACQUIRE, reason).toString())
            .contains("RESOURCE_LEASE_TIMEOUT").doesNotContain("leaseId");
      }
      assertThat(queued.isDone()).isFalse();
      assertThat(call(mvc, holder.token(), RELEASE, Map.of("leaseId", held))
          .at("/structuredContent/released").asBoolean()).isTrue();
      assertThat(queued.get(2, TimeUnit.SECONDS).at("/structuredContent/granted").asBoolean())
          .isTrue();
      assertThat(leases.observePositions(board.id())).isEmpty();
    }
  }

  @Test
  void authorizesEachListAndCallOnTheCachedEndpoint(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access) throws Exception {
    final String external = access.issue(board.id());
    final String revoked;
    try (final McpConnection writer = write(access);
         final McpConnection other = write(access);
         final McpConnection reader = access.connect(board, Optional.empty()).orElseThrow()) {
      revoked = writer.token();
      mvc.perform(request("tools/list", "{}").header("Authorization", "Bearer " + revoked))
          .andExpect(jsonPath("$.result.tools", hasSize(16)))
          .andExpect(jsonPath("$.result.tools[*].name", hasItems(ACQUIRE, RELEASE)));
      final Map<String, String> input = Map.of("reason", "compile");
      final JsonNode granted = call(mvc, revoked, ACQUIRE, input).path("structuredContent");
      assertThat(granted.path("granted").asBoolean()).isTrue();
      final String lease = granted.path("leaseId").asText();
      assertThat(UUID.fromString(lease)).isNotNull();
      final Map<String, String> release = Map.of("leaseId", lease);
      for (final String token : List.of(reader.token(), external)) {
        mvc.perform(request("tools/list", "{}").header("Authorization", "Bearer " + token))
            .andExpect(jsonPath("$.result.tools", hasSize(14)));
        assertThat(call(mvc, token, ACQUIRE, input).toString()).contains("NOT_AUTHORIZED");
        assertThat(call(mvc, token, RELEASE, release).toString()).contains("NOT_AUTHORIZED");
      }
      assertThat(call(mvc, other.token(), RELEASE, release).path("isError").asBoolean()).isTrue();
      assertThat(call(mvc, revoked, ACQUIRE, input).path("structuredContent")).isEqualTo(granted);
      for (final String reason : List.of("   ", "x".repeat(257))) {
        assertThat(call(mvc, revoked, ACQUIRE, Map.of("reason", reason)).path("isError")
            .asBoolean()).isTrue();
      }
      assertThat(call(mvc, revoked, ACQUIRE, Map.of("reason", "ok", "run", "other"))
          .path("isError").asBoolean()).isTrue();
      assertThat(call(mvc, revoked, RELEASE, Map.of("leaseId", "1-2-3-4-5"))
          .path("isError").asBoolean()).isTrue();
      assertThat(call(mvc, revoked, RELEASE, release).at("/structuredContent/released")
          .asBoolean()).isTrue();
      assertThat(call(mvc, revoked, RELEASE, release).at("/structuredContent/released")
          .asBoolean()).isTrue();
    }
    mvc.perform(request("tools/list", "{}").header("Authorization", "Bearer " + revoked))
        .andExpect(status().isUnauthorized());
  }

  private McpConnection write(BoardMcpAccess access) {
    return access.connectWrite(board, Optional.empty(), UUID.randomUUID(), Duration.ofMinutes(1))
        .orElseThrow();
  }

  private static JsonNode call(MockMvc mvc, String token, String name, Map<String, ?> args)
      throws Exception {
    final String params = JSON.writeValueAsString(Map.of("name", name, "arguments", args));
    final byte[] response = mvc.perform(request("tools/call", params)
            .header("Authorization", "Bearer " + token)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsByteArray();
    return JSON.readTree(response).path("result");
  }

  private static MockHttpServletRequestBuilder request(String method, String params) {
    return post(PATH).header("Host", "127.0.0.1:8081").with(request -> {
      request.setLocalPort(8081);
      return request;
    }).accept("application/json", "text/event-stream").contentType("application/json")
        .content("""
            {"jsonrpc":"2.0","id":1,"method":"%s","params":%s}
            """.formatted(method, params));
  }
}

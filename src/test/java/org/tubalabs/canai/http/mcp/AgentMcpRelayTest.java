package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator.ValidationResponse;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.tubalabs.canai.app.agent.LocalJmx;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.SubtaskCommand;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;
import reactor.core.publisher.Mono;

@Tag("automated-integration")
@Timeout(15)
class AgentMcpRelayTest {
  private final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
  private final AgentBoardRoute route = new AgentBoardRoute();
  private final UUID exchange = UUID.randomUUID();
  private final Run run = ResourceLeaseManager.service().open(board.id(), exchange,
      Duration.ofHours(1), Instant.now().plusSeconds(3600));
  private final Scope write = new Scope(board, Optional.of("pinned"), Instant.MAX, Origin.MANAGED,
      Optional.of(run), Optional.of(exchange), Optional.empty());
  private final Scope read = new Scope(board, Optional.empty(), Instant.MAX, Origin.MANAGED,
      Optional.empty());
  private final TestingOperations operations = mock(TestingOperations.class);
  private McpStatelessSyncServer server;
  private McpStatelessServerHandler handler;

  @BeforeEach
  void start() {
    final McpStatelessServerTransport transport = mock(McpStatelessServerTransport.class);
    when(transport.closeGracefully()).thenReturn(Mono.empty());
    final List<BoardTool> local = new ResourceLeaseTools().tools(board);
    server = BoardTools.server(new AgentMcpTransport(transport, route, local), local, route);
    final ArgumentCaptor<McpStatelessServerHandler> captured =
        ArgumentCaptor.forClass(McpStatelessServerHandler.class);
    verify(transport).setMcpHandler(captured.capture());
    handler = captured.getValue();
  }

  @AfterEach
  void stop() {
    server.close();
    route.close();
    run.close();
  }

  @Test
  void pagesKnowledgeThroughManagedDiscoveryAndValidation() throws Exception {
    final BoardMemoryManager catalogs = mock(BoardMemoryManager.class);
    when(catalogs.revision(board, "pinned")).thenReturn(KnowledgeSearchContract.version());
    bind(application(new KnowledgeTools(catalogs)));
    final ListToolsResult listed = (ListToolsResult) send(write, "tools/list", Map.of()).result();
    new KnowledgeSearchContract(args -> call(write, "search_knowledge", args))
        .check(listed.tools());
    assertThat(call(write, "search_knowledge", Map.of("revision", "different")).isError()).isTrue();
  }

  @Test
  void firstCallAfterHandoverNeedsNoValidatorLookupOnTheJmxThread() throws Exception {
    bind(application("id", "get_lesson"));
    // A JMX callback can lack the application class loader that sees the packaged provider.
    try (final MockedStatic<McpJsonDefaults> sdk = mockStatic(McpJsonDefaults.class,
        CALLS_REAL_METHODS)) {
      sdk.when(McpJsonDefaults::getSchemaValidator)
          .thenThrow(new ServiceConfigurationError("No JsonSchemaValidatorSupplier"));
      assertThat(call(read, "get_lesson", Map.of("id", "lesson")).content().toString())
          .contains("lesson");
      assertThat(call(read, "get_lesson", Map.of("id", 42)).isError()).isTrue();
    }
  }

  @Test
  void unusableValidatorStopsTheReplacementBeforeItCanTakeOver() throws Exception {
    bind(application("previous"));
    final JsonSchemaValidator broken = mock(JsonSchemaValidator.class);
    when(broken.validate(Map.of("type", "object"), Map.of()))
        .thenReturn(ValidationResponse.asInvalid("Schema unavailable"));
    try (final MockedStatic<McpJsonDefaults> sdk = mockStatic(McpJsonDefaults.class)) {
      sdk.when(McpJsonDefaults::getSchemaValidator).thenReturn(broken);
      assertThatThrownBy(() -> bind(application("next"))).isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("Schema unavailable");
    }
    assertThat(names(read)).containsExactly("previous");
  }

  @Test
  void sameListenerUsesTheReplacementToolAndItsNewSchema() throws Exception {
    bind(application("first"));
    assertThat(names(read)).containsExactly("first");
    bind(application("second"));
    assertThat(names(read)).containsExactly("second");
    assertThat(call(write, "first", Map.of()).isError()).isTrue();
    assertThat(call(write, "second", Map.of("second", "value")).content().toString())
        .contains("value", "pinned");
    assertThat(call(write, "second", Map.of("first", "old")).isError()).isTrue();
    assertThat(call(write, "private_tool", Map.of()).isError()).isTrue();
  }

  @Test
  void liveSchemaCanExtendTheSameToolWhileOldInstructionsStillWork() throws Exception {
    final String name = "check_item";
    bind(application("existing", name));
    assertThat(call(read, name, Map.of()).isError()).isFalse();
    assertThat(call(read, name, Map.of("option", "yes")).isError()).isTrue();
    bind(application("option", name));
    assertThat(call(read, name, Map.of("option", "yes")).content().toString()).contains("yes");
    assertThat(call(read, name, Map.of()).isError()).isFalse();
    final ListToolsResult tools = (ListToolsResult) send(read, "tools/list", Map.of()).result();
    assertThat(tools.tools()).singleElement().satisfies(tool ->
        assertThat(tool.inputSchema().toString()).contains("option"));
  }

  @Test
  void subtaskStatusGoesToTheCurrentAppOnlyForAnImplementationGrant() throws Exception {
    bind(application("fresh"));
    final Map<String, Object> status = Map.of("subtask", Map.of("action", "status",
        "sequence", 0, "item", 0, "evidence", ""));
    assertThat(names(write)).contains("acquire_resource_lease")
        .doesNotContain("refresh_testing", "publish_testing");
    when(operations.legacyRun(board)).thenReturn(true);
    assertThat(names(write)).contains("refresh_testing", "publish_testing",
        "acquire_resource_lease").doesNotContain("private_tool");
    assertThat(names(read)).containsExactly("fresh");
    assertThat(call(read, "refresh_testing", status).isError()).isTrue();
    assertThat(call(write, "refresh_testing", Map.of("subtask", Map.of())).isError()).isTrue();
    verify(operations, times(2)).legacyRun(board);
    final SubtaskCommand command = new SubtaskCommand("status", 0L, 0, "");
    when(operations.subtask(board, exchange, command)).thenReturn(Optional.of("NEXT 1"));
    assertThat(call(write, "refresh_testing", status).content().toString()).contains("NEXT 1");
    verify(operations).subtask(board, exchange, command);
  }

  @Test
  void discoveryWaitsDuringHandoverWithoutReturningPreviousOrPartialTools() throws Exception {
    bind(application("before"));
    assertThat(names(write)).contains("before");
    final AgentBoardMBean paused = mock(AgentBoardMBean.class);
    final CountDownLatch waiting = new CountDownLatch(1);
    when(paused.tools(anyString())).thenAnswer(invocation -> {
      waiting.countDown();
      return "";
    });
    bind(paused);
    final CompletableFuture<List<String>> pending = CompletableFuture.supplyAsync(
        () -> names(write));
    assertThat(waiting.await(3, TimeUnit.SECONDS)).isTrue();
    assertThat(pending).isNotDone();
    bind(application("after"));
    assertThat(pending.get(3, TimeUnit.SECONDS)).contains("after").doesNotContain("before");
    run.close();
    final JSONRPCResponse failed = send(write, "tools/list", Map.of());
    assertThat(failed.result()).isNull();
    assertThat(failed.error().message()).contains("unavailable");
  }

  private AgentBoard application(String name) {
    return application(name, name);
  }

  private AgentBoard application(String field, String name) {
    final Tool tool = Tool.builder(name, Map.<String, Object>of("type", "object",
        "properties", Map.of(field, Map.of("type", "string")), "additionalProperties", false))
        .description("Current tool").build();
    final BoardToolSet tools = ignored -> List.of(
        new BoardTool(tool, BoardTool.Access.AUTHENTICATED, (context, request) ->
            CallToolResult.builder().isError(false).addTextContent(request.arguments().get(field)
                + " " + BoardMcpController.scope(context).orElseThrow().revision().orElse(""))
                .build()),
        new BoardTool(Tool.builder("private_tool", Map.<String, Object>of("type", "object"))
            .build(), BoardTool.Access.PROPOSAL, (context, request) -> {
              throw new AssertionError("Private tool reached from managed ticket");
            }));
    return application(tools);
  }

  private AgentBoard application(BoardToolSet tools) {
    final McpUsage usage = mock(McpUsage.class);
    return new AgentBoard(new RestartAdmission(), id -> Optional.of(board),
        new BoardTools(List.of(tools, new TestingTools(operations)), usage), usage, operations);
  }

  private void bind(AgentBoardMBean app) throws Exception {
    final JMXConnector connector = mock(JMXConnector.class);
    final MBeanServerConnection mbeans = mock(MBeanServerConnection.class);
    when(connector.getMBeanServerConnection()).thenReturn(mbeans);
    when(mbeans.isRegistered(new ObjectName(AgentBoardMBean.NAME))).thenReturn(true);
    route.bind(new BoardCallbackLink(() -> new LocalJmx<>(connector, app)));
  }

  private List<String> names(Scope scope) {
    final ListToolsResult list = (ListToolsResult) send(scope, "tools/list", Map.of()).result();
    return list.tools().stream().map(Tool::name).toList();
  }

  private CallToolResult call(Scope scope, String name, Map<String, Object> args) {
    return (CallToolResult) send(scope, "tools/call", Map.of("name", name, "arguments", args))
        .result();
  }

  private JSONRPCResponse send(Scope scope, String method, Map<String, Object> params) {
    return handler.handleRequest(key -> scope, new JSONRPCRequest(method, 1, params)).block();
  }
}

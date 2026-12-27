package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.BoardRegistrationFixture;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.ai.McpConnection;

class KnowledgeToolsTest {
  @Test
  void pagesKnowledgeAtTheReturnedRevisionAfterTheCatalogChanges() throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final BoardMemoryManager catalogs = mock(BoardMemoryManager.class);
    final KnowledgeVersion pinned = KnowledgeSearchContract.version();
    when(catalogs.current(board)).thenReturn(pinned, KnowledgeVersion.disabled());
    when(catalogs.revision(board, pinned.revision())).thenReturn(pinned);
    final InMemoryMcp transport = new InMemoryMcp();
    final McpStatelessSyncServer server = transport.start(new KnowledgeTools(catalogs), board);
    try (final McpSyncClient client = transport.client()) {
      final KnowledgeSearchContract contract = new KnowledgeSearchContract(args ->
          client.callTool(new CallToolRequest("search_knowledge", args, Map.of())));
      contract.check(client.listTools().tools());
    } finally {
      server.close();
    }
  }

  @Test
  void readsOnlyApprovedContentAndHonorsTheBoundVersion(@TempDir Path home) throws IOException {
    final BoardBaseService boards = BoardRegistrationFixture.registrations(
        new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = BoardRegistrationFixture.register(boards, "board", "checkout");
    final BoardSettingsManager policy = mock(BoardSettingsManager.class);
    final BoardMemoryManager catalogs = new BoardMemoryManager(boards, Optional.of(policy));
    final MemoryService catalog = catalogs.forBoard(board);
    final MemoryDbo product = catalog.createProduct("Policy", List.of("Build"), "First");
    catalogs.lessonsForBoard(board).create("Tip", "Check both", List.of("QA"), Optional.empty());
    final String revision = catalogs.current(board).revision();
    catalog.saveMemory(product.toBuilder().memory("Second").build());
    final String id = product.entryId().toString();
    final KnowledgeTools tools = new KnowledgeTools(catalogs);
    final InMemoryMcp transport = new InMemoryMcp();
    final McpStatelessSyncServer server = transport.start(tools, board);
    try (final McpSyncClient client = transport.client()) {
      final Map<String, String> descriptions = client.listTools().tools().stream()
          .collect(Collectors.toMap(Tool::name, Tool::description));
      assertThat(descriptions.keySet()).containsExactlyInAnyOrder(
          "get_product_knowledge", "get_lesson", "search_knowledge", "list_categories",
          "get_knowledge_attachment");
      assertThat(descriptions.get("get_product_knowledge")).contains("approved Product knowledge",
          "product behaviour, requirements and their rationale");
      assertThat(descriptions.get("get_lesson")).contains("advisory Lesson",
          "reusable engineering discoveries, techniques and pitfalls",
          "never override product requirements");
      assertThat(descriptions.get("search_knowledge")).contains("approved Product knowledge",
          "product behaviour, requirements", "advisory engineering Lessons");
      final CallToolResult old = client.callTool(new CallToolRequest("get_product_knowledge",
          Map.of("id", id, "revision", revision), Map.of()));
      assertThat(old.isError()).isFalse();
      assertThat(old.structuredContent().toString()).contains("First").doesNotContain("Second");
      final CallToolResult current = client.callTool(new CallToolRequest("get_product_knowledge",
          Map.of("id", id), Map.of()));
      assertThat(current.structuredContent().toString()).contains("Second");
      assertThat(client.callTool(new CallToolRequest("search_knowledge",
          Map.of("category", "qa"), Map.of())).structuredContent().toString()).contains("Tip");
      assertThat(tools.call(board, KnowledgeTool.GET_PRODUCT_KNOWLEDGE,
          Map.of("id", id, "revision", catalogs.current(board).revision()), revision)
          .isError()).isTrue();
      when(policy.knowledgeDisabled(board)).thenReturn(true);
      for (final KnowledgeTool tool : KnowledgeTool.values()) {
        assertThat(tools.call(board, tool, Map.of(), revision).content().toString())
            .contains("KNOWLEDGE_DISABLED");
      }
      when(policy.knowledgeDisabled(board)).thenReturn(false);
      assertThat(catalogs.current(board).snapshot().lessons()).hasSize(1);
      assertThat(tools.call(board, KnowledgeTool.GET_PRODUCT_KNOWLEDGE,
          Map.of("id", id), revision).isError()).isFalse();
    } finally {
      server.close();
    }
  }

  @Test
  void tokensExpireWhenClosedAndCannotCrossBoards(@TempDir Path home) throws IOException {
    final BoardBaseService boards = BoardRegistrationFixture.registrations(
        new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = BoardRegistrationFixture.register(boards, "one", "checkout");
    BoardRegistrationFixture.register(boards, "two", "checkout");
    final BoardMcpAccess access = new BoardMcpAccess(boards, mock(ResourceLeaseManager.class),
        new RestartAdmission());
    final WebServerInitializedEvent started = mock(WebServerInitializedEvent.class);
    final WebServer listener = mock(WebServer.class);
    when(started.getWebServer()).thenReturn(listener);
    when(listener.getPort()).thenReturn(8081);
    access.listening(started);
    final McpConnection grant = access.connect(board, Optional.empty()).orElseThrow();
    final String auth = "Bearer " + grant.token();
    assertThat(access.authorize("one", auth)).isPresent();
    assertThat(access.authorize("two", auth)).isEmpty();
    grant.close();
    assertThat(access.authorize("one", auth)).isEmpty();
  }
}

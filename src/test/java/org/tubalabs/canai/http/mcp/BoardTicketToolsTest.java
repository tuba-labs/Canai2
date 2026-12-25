package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.mcp.McpUsage;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.ticket.execution.TestingOperations;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.AuthorType;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.IdGenerator;

class BoardTicketToolsTest extends TicketRepositoryFixture {
  private static final JsonMapper JSON = new JsonMapper();
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("first", "First", "path", "key");
  private final BoardTicketManager boards = mock(BoardTicketManager.class);
  private final BoardTicketTools tools = new BoardTicketTools(boards);
  private McpStatelessSyncServer server;
  private McpSyncClient client;

  @BeforeEach
  void connect() throws IOException {
    when(boards.cachedDisplay(BOARD)).thenAnswer(ignored -> Optional.of(store.display()));
    when(boards.forBoard(BOARD)).thenAnswer(ignored -> store);
    final InMemoryMcp transport = new InMemoryMcp();
    server = transport.start(tools, BOARD);
    client = transport.client();
  }

  @AfterEach
  void disconnect() {
    if (client != null) {
      client.close();
    }
    if (server != null) {
      server.close();
    }
  }

  @Test
  void distinguishesAnUnopenedCacheFromACompleteMiss() throws IOException {
    when(boards.cachedDisplay(BOARD)).thenReturn(Optional.empty())
        .thenReturn(Optional.of(store.display()));
    error("search_tickets", Map.of(), "UNAVAILABLE");
    final JsonNode empty = call("search_tickets", Map.of());
    assertThat(empty.get("tickets")).isEmpty();
    assertThat(empty.get("unavailable").asInt()).isZero();
    assertThat(empty.path("partial").asBoolean()).isFalse();
    verify(boards, never()).display(BOARD);
    verify(boards, never()).forBoard(BOARD);
  }

  @Test
  void managedSearchKeepsTheExistingCallAndResultShape() throws IOException {
    done(create());
    open();
    final TicketId id = create().id();
    final McpUsage usage = mock(McpUsage.class);
    final AgentBoard agent = new AgentBoard(new RestartAdmission(), key -> Optional.of(BOARD),
        new BoardTools(List.of(tools), usage), usage, mock(TestingOperations.class));
    final String request = AgentJson.encode(new AgentBoardMBean.Request(BOARD, Optional.empty(),
        "search_tickets", Map.of("text", "Ticket TITLE", "limit", 1), Map.of()));
    final JsonNode result = JSON.readTree(agent.read(request));
    assertThat(result.at("/structuredContent/tickets/0/id").asText()).isEqualTo(id.value());
    assertThat(result.at("/structuredContent/unavailable").asInt(-1)).isZero();
    assertThat(result.at("/structuredContent/partial").asBoolean()).isTrue();
    assertThat(JSON.readTree(result.at("/content/0/text").asText()))
        .isEqualTo(result.get("structuredContent"));
    verify(boards, never()).forBoard(BOARD);
  }

  @Test
  void pagesCachedMatchesDuringStartupAndReadsUncachedDetailsDirectly() throws IOException {
    final TicketId old = done(matching("CA-261101-AAAAAA")).id();
    final TicketId active = matching("CA-261102-BBBBBB").id();
    open();
    final TicketId recent = done(matching("CA-261103-CCCCCC")).id();
    final UUID revision = store.displayRevision();
    final JsonNode first = call("search_tickets", Map.of("limit", 1));
    assertThat(first.at("/tickets/0/id").asText()).isEqualTo(active.value());
    assertThat(first.path("partial").asBoolean()).isTrue();
    final JsonNode last = call("search_tickets", Map.of("limit", 1,
        "cursor", first.get("nextCursor").asText()));
    assertThat(last.at("/tickets/0/id").asText()).isEqualTo(recent.value());
    assertThat(last.at("/tickets/0/status").asText()).isEqualTo("DONE");
    assertThat(last.path("partial").asBoolean()).isTrue();
    assertThat(last.has("nextCursor")).isFalse();
    final JsonNode absent = call("search_tickets", Map.of("text", old.value()));
    assertThat(absent.get("tickets")).isEmpty();
    assertThat(absent.path("partial").asBoolean()).isTrue();
    assertThat(store.displayRevision()).isEqualTo(revision);
    assertThat(store.historyLoaded()).isFalse();
    verify(boards, never()).forBoard(BOARD);
    assertThat(detail("get_ticket", old).get("description").asText())
        .isEqualTo("Description [literal]");
    assertThat(store.historyLoaded()).isFalse();
    store.reconcileArchive();
    final JsonNode full = call("search_tickets", Map.of("text", old.value()));
    assertThat(full.path("partial").asBoolean()).isFalse();
    assertThat(full.at("/tickets/0/id").asText()).isEqualTo(old.value());
  }

  @Test
  void excludesPrivateMatchesAndRejectsDirectEvidenceReads() {
    store.allowYoloWhen(() -> true);
    final TicketId id = store.tickets().createTicket(draft("Hidden", "Secret").toBuilder()
        .type(TicketType.YOLO).implementationEngine(new EngineChoice("codex", null, null))
        .build()).id();
    assertThat(call("search_tickets", Map.of("text", "Hidden")).get("tickets")).isEmpty();
    error("get_ticket", Map.of("id", id.value()), "MISSING");
    error("get_ticket_history", Map.of("id", id.value()), "MISSING");
  }

  @Test
  void discoversOnlyReadToolsAndReadsPublicEvidenceWithoutWriting() throws Exception {
    final List<Tool> listed = client.listTools().tools();
    assertThat(listed).extracting(Tool::name).containsExactlyInAnyOrder("search_tickets",
        "get_ticket", "get_ticket_design", "get_ticket_comments", "get_ticket_tests",
        "get_ticket_history");
    assertThat(listed).allSatisfy(tool -> {
      assertThat(tool.annotations().readOnlyHint()).isTrue();
      assertThat(tool.inputSchema()).containsEntry("additionalProperties", false);
    });
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("private-file", "text/plain",
        () -> new ByteArrayInputStream("private-content".getBytes()));
    final TicketGitRepoStorage.Origin origin =
        new TicketGitRepoStorage.Origin(UUID.randomUUID(), UUID.randomUUID());
    final TicketDbo initial = store.register(draft("title", "Public\npassword=private-pass"),
        List.of("Workflow"), List.of("First", "Second"), List.of(upload), "private-user",
        List.of(), Optional.of(origin));
    final TicketId id = initial.id();
    assertThat(detail("get_ticket_design", id).get("design").isNull()).isTrue();
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    store.design().saveDesign(id, "Decision\nCANAI_MCP_TOKEN=private-credential");
    store.prompts().create(id, PromptType.DESIGN, ENGINE, "private-prompt", Optional.empty());
    store.comments().add(id, "private-user", "Feedback", Optional.of(AuthorType.HUMAN));
    store.comments().add(id, "unknown", "Legacy");
    store.comments().add(id, "Bot", "private-log", Optional.of(AuthorType.SYSTEM));
    store.comments().add(id, "Agent", "private-reply", Optional.of(AuthorType.AI));
    final TicketInputDbo round = store.input().request(id, running.version(), "Which?");
    store.input().answer(id, running.version(), round.id(), "Option B\nBearer private-bearer");
    final Map<Path, String> before = snapshot();
    assertThat(detail("get_ticket", id).toString()).contains("First", "Second", "Public");
    assertThat(detail("get_ticket_design", id).toString())
        .contains("Decision", "Which?", "Option B", "ANSWERED");
    assertThat(detail("get_ticket_comments", id).toString())
        .contains("HUMAN", "Feedback", "UNATTRIBUTED", "Legacy", "DESIGNING");
    assertThat(detail("get_ticket_tests", id).path("iterations").isEmpty()).isTrue();
    assertThat(detail("get_ticket_history", id).toString()).contains("TODO", "DESIGNING")
        .doesNotContain(origin.investigation().toString(), origin.proposal().toString());
    assertThat(call("search_tickets", Map.of("text", "private-pass")).get("tickets").isEmpty())
        .isTrue();
    assertThat(snapshot()).isEqualTo(before);
  }

  @Test
  void resolvesProvenanceAcrossArchiveMonthsAndReopen() throws IOException {
    final TicketDbo first = done(matching("CA-261101-AAAAAA"));
    final TicketGitRepoStorage december = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.offset(CLOCK, Duration.ofDays(10)), () -> DEFAULTS);
    final TicketDbo later = december.register(draft("Later", "Example [literal]").toBuilder()
        .candidateId(Optional.of(new TicketId("CA-261201-BBBBBB"))).build(),
        List.of("Work flow"), List.of(), List.of(), "human");
    december.tickets().saveTicket(later.toBuilder().status(TicketStatus.DONE).build());
    store.refresh();
    final TicketDbo active = matching("CA-261204-CCCCCC");
    done(create());
    final Map<String, Object> filters = new HashMap<>(Map.of("category", "  WORK  FLOW ",
        "text", "[LITERAL]", "status", "DONE", "limit", 1));
    final JsonNode page = call("search_tickets", filters);
    assertThat(page.at("/tickets/0/id").asText()).isEqualTo(first.id().value());
    filters.put("cursor", page.get("nextCursor").asText());
    final JsonNode next = call("search_tickets", filters);
    assertThat(next.at("/tickets/0/id").asText()).isEqualTo(later.id().value());
    assertThat(next.has("nextCursor")).isFalse();
    filters.put("text", "changed");
    error("search_tickets", filters, "INVALID_INPUT");
    assertThat(call("search_tickets", Map.of("text", "[literal]")).get("tickets")).hasSize(3);
    assertThat(call("search_tickets", Map.of("text", active.id().value().toLowerCase()))
        .at("/tickets/0/status").asText()).isEqualTo("TODO");
    assertThat(detail("get_ticket", first.id()).at("/summary/closure").asText())
        .isEqualTo("UNKNOWN");
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.TODO).build());
    assertThat(detail("get_ticket", first.id()).at("/summary/closure").asText())
        .isEqualTo("ACTIVE");
  }

  @Test
  void isolatesBoardsAndRejectsSelectorsPathsAndMutations() throws IOException {
    final TicketId id = create().id();
    final BoardBaseDbo other = new BoardBaseDbo("other", "Other", "different", "key");
    final TicketGitRepoStorage second = new TicketGitRepoStorage(
        Files.createDirectory(checkout.resolve("other")), new IdGenerator(), CLOCK, () -> DEFAULTS);
    second.tickets().createTicket(draft("Other board", "Other description").toBuilder()
        .candidateId(Optional.of(id)).build());
    when(boards.forBoard(other)).thenReturn(second);
    final InMemoryMcp transport = new InMemoryMcp();
    final McpStatelessSyncServer otherServer = transport.start(tools, other);
    try (final McpSyncClient otherClient = transport.client()) {
      final CallToolRequest request = new CallToolRequest("get_ticket", Map.of("id", id.value()),
          Map.of());
      assertThat(otherClient.callTool(request)
          .content().toString()).contains("Other description").doesNotContain("First line");
      assertThat(detail("get_ticket", id).toString()).contains("First line")
          .doesNotContain("Other");
    } finally {
      otherServer.close();
    }
    for (final String key : List.of("board", "path", "revision", "delete", "status")) {
      error("get_ticket", Map.of("id", id.value(), key, "other"), "INVALID_INPUT");
    }
    for (final String bad : List.of("../ticket.yml", id.shortId(), id + " ", id.value()
        .toLowerCase())) {
      error("get_ticket", Map.of("id", bad), "INVALID_INPUT");
    }
    error("get_ticket", Map.of("id", "CA-260102-XXXXXX"), "MISSING");
    error("search_tickets", Map.of("limit", 101), "INVALID_INPUT");
    error("search_tickets", Map.of("status", "done"), "INVALID_INPUT");
    Files.createDirectories(checkout.resolve(".canai/.ticket-work").resolve(id.value()));
    // A cold process has no consistent fallback for an interrupted journal.
    open();
    error("get_ticket", Map.of("id", id.value()), "UNAVAILABLE");
    final JsonNode page = call("search_tickets", Map.of());
    assertThat(page.get("unavailable").asInt()).isOne();
    assertThat(page.path("partial").asBoolean()).isTrue();
  }

  @Test
  void continuesLongUnicodeAndRejectsStaleChildSnapshots() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final String body = "✈🌿".repeat(8300);
    final TicketCommentDbo comment = store.comments().add(id, "human", body);
    final JsonNode first = detail("get_ticket_comments", id);
    final String cursor = first.path("nextCursor").asText();
    final StringBuilder text = new StringBuilder();
    JsonNode page = first;
    while (true) {
      text.append(page.get("jsonFragment").asText());
      if (!page.has("nextCursor")) {
        break;
      }
      page = call("get_ticket_comments", Map.of("id", id.value(),
          "cursor", page.get("nextCursor").asText()));
    }
    assertThat(JSON.readTree(text.toString()).at("/comments/0/content").asText()).isEqualTo(body);
    store.comments().edit(id, comment.id(), "Changed");
    assertThat(store.metadata(id).version()).isEqualTo(ticket.version());
    error("get_ticket_comments", Map.of("id", id.value(), "cursor", cursor),
        "RETRY_WITHOUT_CURSOR");
  }

  private Map<Path, String> snapshot() throws IOException {
    final Map<Path, String> files = new HashMap<>();
    try (final Stream<Path> paths = Files.walk(checkout)) {
      for (final Path file : paths.filter(Files::isRegularFile).toList()) {
        files.put(file, Files.getLastModifiedTime(file) + Files.readString(file));
      }
    }
    return files;
  }

  private TicketDbo matching(String id) {
    return store.register(draft("Ticket", "Description [literal]").toBuilder()
        .candidateId(Optional.of(new TicketId(id))).build(), List.of("Work flow"),
        List.of(), List.of(), "human");
  }

  private TicketDbo done(TicketDbo ticket) {
    return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
  }

  private TicketDraft draft(String title, String text) {
    return new TicketDraft(title, text, TicketPriority.HIGH, false, ENGINE, ENGINE);
  }

  private JsonNode detail(String tool, TicketId id) {
    return call(tool, Map.of("id", id.value()));
  }

  private JsonNode call(String tool, Map<String, Object> args) {
    final CallToolResult result = client.callTool(new CallToolRequest(tool, args, Map.of()));
    assertThat(result.isError()).as(result.toString()).isFalse();
    assertThat(result.toString()).doesNotContain("private-", checkout.toString());
    return JSON.valueToTree(result.structuredContent());
  }

  private void error(String tool, Map<String, Object> args, String expected) {
    final CallToolResult result = client.callTool(new CallToolRequest(tool, args, Map.of()));
    assertThat(result.isError()).isTrue();
    final String message = result.content().toString();
    assertThat(message).doesNotContain(checkout.toString());
    if (expected.equals("INVALID_INPUT")) {
      // The SDK rejects schema violations before invoking the tool handler.
      assertThat(message).containsAnyOf(expected, "input validation failed");
    } else {
      assertThat(message).contains(expected);
    }
  }
}

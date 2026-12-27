package org.tubalabs.canai.http.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.BoardRegistrationFixture;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;

class KnowledgeAttachmentTest {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String READ = "get_knowledge_attachment";

  @Test
  void pagesTextAcrossUtf8BoundariesOnlyForItsApprovedRevision(@TempDir Path home)
      throws IOException {
    final BoardBaseService boards = BoardRegistrationFixture.registrations(
        new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = BoardRegistrationFixture.register(boards, "board", "checkout");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final MemoryService products = manager.forBoard(board);
    final MemoryDbo product = products.createProduct("Guide", List.of("UI"), "Before");
    final String before = products.current().revision();
    final String text = "a".repeat(8189) + "🌐\r\nEnd.";
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("guide.txt", "text/plain",
        () -> new ByteArrayInputStream(text.getBytes(UTF_8)));
    final String reference = KnowledgeAttachments.reference(upload.id());
    final String body = manager.attachments(board).save(Kind.PRODUCT, product.entryId(),
        reference + " and " + reference, List.of(upload), updated -> {
          products.saveReviewed(product.toBuilder().memory(updated).build(), product.revision());
          return updated;
        });
    final String pin = products.current().revision();
    final MemoryDbo other = products.createProduct("Another", List.of("UI"), body);
    products.deleteMemory(product);
    final KnowledgeTools tools = new KnowledgeTools(new BoardMemoryManager(boards));
    final InMemoryMcp transport = new InMemoryMcp();
    final McpStatelessSyncServer server = transport.start(tools, board);
    try (final McpSyncClient client = transport.client()) {
      final String id = product.entryId().toString();
      final Map<String, Object> lookup = Map.of("id", id, "revision", pin);
      final JsonNode entry = call(client, "get_product_knowledge", lookup);
      final JsonNode search = call(client, "search_knowledge", Map.of("revision", pin));
      assertThat(search.at("/entries/0/attachmentCount").asInt()).isOne();
      assertThat(search.toString()).doesNotContain("guide.txt");
      assertThat(entry.get("attachments")).hasSize(1);
      assertThat(entry.at("/attachments/0/name").asText()).isEqualTo("guide.txt");
      final String file = entry.at("/attachments/0/attachmentId").asText();
      assertThat(body).contains(file).doesNotContain(upload.id().toString());
      final Map<String, Object> args = Map.of("id", id, "attachmentId", file, "encoding", "utf-8");
      final KnowledgeTool read = KnowledgeTool.GET_KNOWLEDGE_ATTACHMENT;
      final CallToolResult first = tools.call(board, read, args, pin);
      final JsonNode page = JSON.valueToTree(first.structuredContent());
      assertThat(page.get("nextOffset").asInt()).isEqualTo(8189);
      final JsonNode last = call(client, READ, Map.of("id", id, "attachmentId", file,
          "revision", pin, "encoding", "utf-8", "offset", page.get("nextOffset").asInt()));
      assertThat(page.get("data").asText() + last.get("data").asText()).isEqualTo(text);
      assertThat(last.has("nextOffset")).isFalse();
      assertThat(tools.call(board, read, args, before).isError()).isTrue();
      assertThat(tools.call(board, read, args, "").isError()).isTrue();
      assertThat(tools.call(board, read, Map.of("id", other.entryId().toString(),
          "attachmentId", file), "").isError()).isTrue();
      assertThat(tools.call(board, read, Map.of("id", id, "attachmentId", file,
          "revision", pin), before).content().toString()).contains("REVISION_UNAVAILABLE");
    } finally {
      server.close();
    }
  }

  @Test
  void readsBinaryLessonFileAndRejectsBadRanges(@TempDir Path home) throws IOException {
    final BoardBaseService boards = BoardRegistrationFixture.registrations(
        new CanaiRuntimeDirectory(home.toString(), ""));
    final BoardBaseDbo board = BoardRegistrationFixture.register(boards, "board", "checkout");
    final BoardMemoryManager manager = new BoardMemoryManager(boards);
    final LessonService lessons = manager.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Tip", "Before", List.of("QA"), Optional.empty());
    final byte[] data = {0, -1, 10, 13, 127};
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("sample.bin",
        "application/octet-stream", () -> new ByteArrayInputStream(data));
    manager.attachments(board).save(Kind.LESSON, lesson.entryId(),
        KnowledgeAttachments.reference(upload.id()), List.of(upload), body ->
            lessons.update(lesson.entryId(), "Tip", body, lesson.categories()));
    final InMemoryMcp transport = new InMemoryMcp();
    final McpStatelessSyncServer server = transport.start(new KnowledgeTools(manager), board);
    try (final McpSyncClient client = transport.client()) {
      final String id = lesson.entryId().toString();
      final JsonNode entry = call(client, "get_lesson", Map.of("id", id));
      final String file = entry.at("/attachments/0/attachmentId").asText();
      final JsonNode page = call(client, READ, Map.of("id", id, "attachmentId", file));
      assertThat(Base64.getDecoder().decode(page.get("data").asText())).containsExactly(data);
      assertThat(page.get("untrustedEvidence").asBoolean()).isTrue();
      for (final Object offset : List.of(-1, 6, 1.2, "0")) {
        assertThat(client.callTool(new CallToolRequest(READ, Map.of("id", id, "attachmentId",
            file, "offset", offset), Map.of())).isError()).isTrue();
      }
    } finally {
      server.close();
    }
  }

  private JsonNode call(McpSyncClient client, String name, Map<String, Object> args) {
    final CallToolResult result = client.callTool(new CallToolRequest(name, args, Map.of()));
    assertThat(result.isError()).as("%s returned %s", name, result.content()).isFalse();
    return JSON.valueToTree(result.structuredContent());
  }
}

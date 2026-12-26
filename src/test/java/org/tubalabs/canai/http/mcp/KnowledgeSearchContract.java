package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.io.IOException;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.TicketId;

record KnowledgeSearchContract(Function<Map<String, Object>, CallToolResult> search) {
  private static final JsonMapper JSON = new JsonMapper();
  private static final String TICKET = "CA-260101-ABC234";

  static KnowledgeVersion version() {
    // IDs 0, 1 and 2 each fail just one of the kind, category and text filters.
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId(TICKET),
        new UUID(1, 0), "test");
    final LessonDbo lesson = new LessonDbo(new UUID(0, 0), "Tip", "Match", List.of("QA"), origin);
    final List<MemoryDbo> products = IntStream.range(1, 105).mapToObj(i ->
        new MemoryDbo("item" + i, false, List.of(i == 1 ? "Build" : "QA"), "Rule " + i,
            i == 2 ? "Other" : "Match", new UUID(0, i), false)).toList();
    return new KnowledgeVersion("pinned", KnowledgeSnapshot.of(products, List.of(lesson)),
        List.of("QA", "Build"), Map.of(), CategoryAliases.NONE);
  }

  void check(List<Tool> tools) throws IOException {
    final Tool tool = tools.stream().filter(t -> t.name().equals("search_knowledge"))
        .findFirst().orElseThrow();
    assertThat(tool.description()).contains("50", "nextOffset as offset");
    final JsonNode schema = JSON.valueToTree(tool.inputSchema());
    assertThat(schema.at("/properties/limit/maximum").isMissingNode()).isTrue();
    final String revision = checkDefaultPage();
    checkSizes(revision);
    traverse(Map.of("revision", revision, "limit", 75), 0);
    traverse(Map.of("revision", revision, "limit", 100, "kind", "product",
        "category", "qa", "text", "MATCH"), 3);
    for (final Object limit : List.of(0, -1, 2.5, "75")) {
      assertThat(search.apply(Map.of("revision", revision, "limit", limit)).isError())
          .as("limit %s", limit).isTrue();
    }
    assertThat(search.apply(Map.of("revision", revision, "offset", -1)).isError()).isTrue();
  }

  private String checkDefaultPage() throws IOException {
    final JsonNode first = page(Map.of());
    assertThat(first.get("entries")).hasSize(20);
    assertThat(first.get("nextOffset").asInt()).isEqualTo(20);
    assertThat(first.at("/entries/0")).isEqualTo(JSON.valueToTree(Map.of(
        "id", new UUID(0, 0).toString(), "kind", "lesson", "categories", List.of("QA"),
        "summary", "Tip", "ticket", TICKET, "source", "test")));
    return first.get("revision").asText();
  }

  private void checkSizes(String revision) throws IOException {
    for (final int size : List.of(1, 17, 50)) {
      final JsonNode result = page(Map.of("revision", revision, "limit", size, "offset", 7));
      assertThat(result.get("entries")).hasSize(size);
      assertThat(result.get("nextOffset").asInt()).isEqualTo(7 + size);
    }
    for (final Number limit : List.of(51, Long.MAX_VALUE, BigInteger.ONE.shiftLeft(80))) {
      final JsonNode last = page(Map.of("revision", revision, "limit", limit, "offset", 55));
      assertThat(last.get("entries")).hasSize(50);
      assertThat(last.has("nextOffset")).isFalse();
    }
  }

  private void traverse(Map<String, Object> query, int firstId) throws IOException {
    final Map<String, Object> args = new HashMap<>(query);
    for (int start = firstId; start < 105; start += 50) {
      final JsonNode result = page(args);
      final int end = Math.min(start + 50, 105);
      assertThat(result.get("entries")).extracting(entry -> entry.get("id").asText())
          .containsExactlyElementsOf(IntStream.range(start, end)
              .mapToObj(i -> new UUID(0, i).toString()).toList());
      if (end == 105) {
        assertThat(result.has("nextOffset")).isFalse();
      } else {
        final int next = result.get("nextOffset").asInt();
        assertThat(next).isEqualTo(end - firstId);
        args.put("offset", next);
      }
    }
  }

  private JsonNode page(Map<String, Object> args) throws IOException {
    final CallToolResult result = search.apply(args);
    assertThat(result.isError()).as("search %s returned %s", args, result.content()).isFalse();
    final JsonNode page = JSON.valueToTree(result.structuredContent());
    assertThat(page.get("revision").asText()).isEqualTo("pinned");
    assertThat(JSON.readTree(((TextContent) result.content().getFirst()).text())).isEqualTo(page);
    return page;
  }
}

package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary;

/** Search advances by ID. Detail continuation covers the complete filtered representation. */
record TicketPages(TicketCursor cursor, TicketArguments args) {
  private static final JsonMapper JSON = JsonMapper.builder()
      .addModule(new Jdk8Module()).addModule(new JavaTimeModule())
      .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
  private static final int PAGE_SIZE = 12000;
  private static final int CATEGORY_LIMIT = 16;

  TicketPages(String board, TicketTool tool, TicketArguments args) {
    this(new TicketCursor(board, tool, args, JSON), args);
  }

  CallToolResult search(TicketSearch search) throws JsonProcessingException {
    final Optional<TicketId> after = args.cursor().map(cursor::searchPosition);
    final TicketSearch.Page page = search.search(args.filter(), after, args.limit());
    final ObjectNode result = JSON.createObjectNode().put("unavailable", page.unavailable());
    if (page.partial()) {
      result.put("partial", true);
    }
    final ArrayNode tickets = result.putArray("tickets");
    Optional<TicketId> next = page.nextAfter();
    int remaining = PAGE_SIZE;
    for (final TicketSummary ticket : page.tickets()) {
      final ObjectNode row = JSON.valueToTree(ticket);
      if (ticket.categories().size() > CATEGORY_LIMIT) {
        row.set("categories", JSON.valueToTree(ticket.categories().subList(0, CATEGORY_LIMIT)));
        row.put("omittedCategories", ticket.categories().size() - CATEGORY_LIMIT);
      }
      remaining -= row.toString().length();
      if (remaining < 0 && !tickets.isEmpty()) {
        next = Optional.of(page.tickets().get(tickets.size() - 1).id());
        break;
      }
      tickets.add(row);
    }
    if (next.isPresent()) {
      result.put("nextCursor", cursor.encode(next.get().value(), ""));
    }
    return result(result);
  }

  CallToolResult detail(Object evidence) throws JsonProcessingException {
    final String json = JSON.writeValueAsString(evidence);
    final int start = args.cursor().map(value -> cursor.offset(value, json)).orElse(0);
    if (json.length() <= PAGE_SIZE) {
      return result((ObjectNode) JSON.readTree(json));
    }
    int end = start + Math.min(PAGE_SIZE, json.length() - start);
    if (Character.isHighSurrogate(json.charAt(end - 1))) {
      end--;
    }
    final ObjectNode page = JSON.createObjectNode().put("id", args.id().orElseThrow().value())
        .put("jsonFragment", json.substring(start, end));
    if (end < json.length()) {
      page.put("nextCursor", cursor.encode(Integer.toString(end), json));
    }
    return result(page);
  }

  private static CallToolResult result(ObjectNode data) throws JsonProcessingException {
    final JsonNode result = data.put("untrustedEvidence", true);
    return CallToolResult.builder().isError(false).structuredContent(result)
        .addTextContent(JSON.writeValueAsString(result)).build();
  }
}

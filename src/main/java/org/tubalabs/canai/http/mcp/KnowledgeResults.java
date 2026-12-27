package org.tubalabs.canai.http.mcp;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

record KnowledgeResults(KnowledgeVersion version) {
  boolean lookup(ObjectNode result, KnowledgeTool tool, Map<String, Object> args,
      KnowledgeAttachments files) throws IOException {
    final boolean attachment = tool == KnowledgeTool.GET_KNOWLEDGE_ATTACHMENT;
    final String input = (String) args.getOrDefault("id", "");
    final UUID id = attachment ? TicketFields.uuid(input) : UUID.fromString(input);
    final Optional<Item> found = items().filter(entry -> id.equals(entry.id())
        && (attachment || (tool == KnowledgeTool.GET_LESSON) == entry.kind().equals("lesson")))
        .findFirst();
    if (found.isEmpty()) {
      return false;
    }
    final Item entry = found.orElseThrow();
    final Kind kind = entry.kind().equals("lesson") ? Kind.LESSON : Kind.PRODUCT;
    final AttachmentResult references = new AttachmentResult(files, kind, id, entry.body());
    if (attachment) {
      return references.read(result, args);
    }
    entry.write(result, true);
    references.list(result);
    return true;
  }

  void search(ObjectNode result, Map<String, Object> args) {
    final String kind = (String) args.getOrDefault("kind", "");
    final String category = (String) args.getOrDefault("category", "");
    final String query = ((String) args.getOrDefault("text", "")).toLowerCase(Locale.ROOT);
    final int limit = pageSize(args.getOrDefault("limit", 20));
    final int offset = (int) args.getOrDefault("offset", 0);
    if (offset < 0 || query.length() > 512 || category.length() > 256
        || !List.of("", "product", "lesson").contains(kind)) {
      throw new IllegalArgumentException("Bad search");
    }
    final String key = MemoryCategoryName.key(version.aliases().canonical(category));
    final List<Item> page = items().filter(item -> kind.isEmpty() || kind.equals(item.kind()))
        .filter(item -> category.isEmpty() || item.categories().stream().anyMatch(name ->
            MemoryCategoryName.key(name).equals(key)))
        .filter(item -> query.isEmpty() || (item.summary() + "\n" + item.body())
            .toLowerCase(Locale.ROOT).contains(query))
        .sorted(Comparator.comparing(Item::id)).skip(offset).limit(limit + 1L).toList();
    final ArrayNode entries = result.putArray("entries");
    page.stream().limit(limit).forEach(item -> item.write(entries.addObject(), false));
    if (page.size() > entries.size()) {
      result.put("nextOffset", offset + entries.size());
    }
  }

  private static int pageSize(Object value) {
    final BigInteger requested = switch (value) {
      case Integer number -> BigInteger.valueOf(number);
      case Long number -> BigInteger.valueOf(number);
      case BigInteger number -> number;
      case null, default -> throw new IllegalArgumentException("Expected an integer limit");
    };
    if (requested.signum() <= 0) {
      throw new IllegalArgumentException("Expected a positive limit");
    }
    return requested.min(BigInteger.valueOf(50)).intValue();
  }

  private Stream<Item> items() {
    return Stream.concat(version.snapshot().products().values().stream().map(entry -> new Item(
        entry.entryId(), "product", entry.memorySummary(), entry.memory(), entry.category(),
        version.origins().get(entry.entryId()))), version.snapshot().lessons().values().stream()
        .map(entry -> new Item(entry.entryId(), "lesson",
            entry.summary(), entry.content(), entry.categories(), entry.origin())));
  }

  private record Item(UUID id, String kind, String summary, String body, List<String> categories,
                      KnowledgeOrigin origin) {
    void write(ObjectNode result, boolean full) {
      result.put("id", id.toString()).put("kind", kind)
          .put("summary", summary.substring(0, Math.min(512, summary.length())));
      final ArrayNode names = result.putArray("categories");
      categories.stream().limit(full ? categories.size() : 50).forEach(names::add);
      if (full) {
        result.put("content", body);
      } else {
        final int attachments = TicketAttachmentReferences.in(body).size();
        if (attachments > 0) {
          result.put("attachmentCount", attachments);
        }
      }
      if (origin != null) {
        result.put("ticket", origin.ticketId().value()).put("source", origin.source());
      }
    }
  }
}

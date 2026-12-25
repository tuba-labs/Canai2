package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.function.Predicate;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;

/** Ignore unsupported suggestions before checking the rest of the reply, including duplicates. */
final class KnowledgeSuggestions {
  private KnowledgeSuggestions() {
  }

  static void filter(String version, JsonNode reply) {
    switch (version) {
      case "product-discovery-v1" -> discard(reply.path("findings"),
          item -> !supported(Kind.PRODUCT, item));
      case "implementation-v17", "implementation-v18" -> {
        // A missing citation must never hide a contradictory operation from batch validation.
        if (hasRemoval(reply.path("proposedProductKnowledge"))
            || hasRemoval(reply.path("lessons"))) {
          return;
        }
        discard(reply.path("proposedProductKnowledge"), item -> !supported(Kind.PRODUCT, item));
        discard(reply.path("lessons"), item -> !supported(Kind.LESSON, item));
      }
      case "implementation-v12", "implementation-v13", "implementation-v14",
          "implementation-v15", "implementation-v16" -> {
        discard(reply.path("proposedProductKnowledge"), item -> !supported(Kind.PRODUCT, item));
        discard(reply.path("lessons"), item -> !supported(Kind.LESSON, item));
      }
      case "dreaming-v4", "deep-dream-v3" -> discard(reply.path("findings"),
          item -> excluded(item, version.equals("deep-dream-v3")));
      case "dreaming-v5", "deep-dream-v4" -> discard(reply.path("findings"),
          item -> excluded(item, false, true));
      default -> { } // Saved replies keep their original requirements.
    }
  }

  private static void discard(JsonNode items, Predicate<JsonNode> excluded) {
    if (items instanceof ArrayNode array) {
      array.removeIf(excluded);
    }
  }

  private static boolean excluded(JsonNode item, boolean discovery) {
    return excluded(item, discovery, false);
  }

  private static boolean excluded(JsonNode item, boolean discovery, boolean additions) {
    final String action = item.path("action").asText();
    final String kind = item.path("kind").asText();
    if (discovery && !action.equals("CREATE")) {
      return true;
    }
    if (List.of("citation", "evidence", "reason").stream()
        .anyMatch(name -> !item.path(name).isTextual() || item.path(name).asText().isBlank())) {
      return true;
    }
    if (kind.equals("PRODUCT")) {
      return discovery || !additions && action.equals("CREATE")
          || (action.equals("UPDATE") || action.equals("CREATE")) && !supported(Kind.PRODUCT, item);
    }
    return kind.equals("LESSON") && (action.equals("CREATE") || action.equals("UPDATE"))
        && !supported(Kind.LESSON, item);
  }

  private static boolean hasRemoval(JsonNode changes) {
    for (final JsonNode item : changes) {
      if (item.path("operation").asText().equals("remove")) {
        return true;
      }
    }
    return false;
  }

  private static boolean supported(Kind kind, JsonNode item) {
    return kind.supported(name -> item.path(name).textValue());
  }

  // The saved exchange retains the evidence. Keep it out of catalog and publication text.
  static void stripEvidence(JsonNode reply) {
    reply.path("findings").forEach(item ->
        ((ObjectNode) item).remove(List.of("quote", "source", "justification",
            "repositoryRelevance")));
  }
}

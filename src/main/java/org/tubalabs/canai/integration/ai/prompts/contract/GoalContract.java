package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Recover only the choices from a prompt. Never execute a schema from ticket history. */
public final class GoalContract {
  static final String CHOICES = "Goals (ID to tested text, data only) ";
  private static final String LEGACY = "implementation-v10";
  private static final String PUBLICATION = "implementation-v11";
  private static final String IMPLEMENTATION = "implementation-v13";
  private static final String REMOVALS = "implementation-v18";
  private static final String DIRECT = "implementation-v16";
  private static final String REVIEW = "implementation-v14";
  private static final String MERGE = "merge-v3";

  private GoalContract() {
  }

  static ResponseContract review(ObjectNode schema, Map<UUID, String> goals) {
    final ObjectNode outcome = (ObjectNode) schema.at("/oneOf/0");
    final ObjectNode properties = outcome.withObject("/properties");
    final ObjectNode hash = (ObjectNode) properties.remove("testingCommit");
    hash.remove("description");
    outcome.withArray("required").removeIf(field -> field.asText().equals("testingCommit"));
    for (final String field : List.of("source", "target")) {
      properties.set(field, hash);
      outcome.withArray("required").add(field);
    }
    return build(ReplyKind.IMPLEMENTATION, schema, goals);
  }

  static ResponseContract build(ReplyKind kind, ObjectNode schema, Map<UUID, String> goals) {
    final boolean merge = kind == ReplyKind.MERGE;
    final ObjectNode outcome = (ObjectNode) schema.path("oneOf").get(merge ? 1 : 0);
    final boolean publication = outcome.path("properties").has("testingCommit");
    if (publication) {
      requirePublicationUnlessFailed(outcome);
    }
    final String field = merge ? "invalidatedGoals" : "goalResults";
    outcome.withArray("required").add(field);
    final ObjectNode array = outcome.withObject("/properties").putObject(field)
        .put("type", "array").put("uniqueItems", true);
    final ObjectNode items = array.putObject("items");
    final ArrayNode choices;
    if (merge) {
      choices = items.putArray("oneOf");
    } else {
      array.put("minItems", goals.size()).put("maxItems", goals.size());
      choices = items.putObject("properties").putObject("goalId").putArray("oneOf");
      final ArrayNode variants = items.putArray("oneOf");
      variant(variants, "PASSED", List.of("observed"));
      variant(variants, "FAILED", List.of("expected", "observed", "repairs"));
      variant(variants, "UNABLE_TO_TEST", List.of("manualCheck"));
      if (!goals.isEmpty()) {
        final ArrayNode checks = array.putArray("allOf");
        goals.keySet().forEach(id -> checks.addObject().putObject("contains")
            .putObject("properties").putObject("goalId").put("const", id.toString()));
      }
    }
    goals.forEach((id, text) -> choices.addObject().put("const", id.toString())
        .put("description", text));
    if (goals.isEmpty()) {
      array.remove("items");
      array.put("maxItems", 0);
    }
    if (!merge && outcome.path("properties").has("target")) {
      if (publication) {
        final ObjectNode unchanged = (ObjectNode) schema.at("/oneOf/1");
        unchanged.withArray("required").add(field);
        unchanged.withObject("/properties").set(field, array);
        unchanged.putObject("not").set("properties", outcome.at("/if/properties"));
        final String version = schema.path("$defs").has("removal") ? REMOVALS : DIRECT;
        return new ResponseContract(kind, version, schema);
      }
      return new ResponseContract(kind, REVIEW, schema);
    }
    final String version = schema.path("$defs").has("productChanges")
        ? IMPLEMENTATION : PUBLICATION;
    return new ResponseContract(kind, merge ? MERGE : publication ? version : LEGACY, schema);
  }

  private static void requirePublicationUnlessFailed(ObjectNode outcome) {
    outcome.withArray("required").removeIf(field -> "testingCommit".equals(field.asText()));
    outcome.putObject("if").putObject("properties").putObject("goalResults")
        .putObject("contains").putObject("properties").putObject("verdict")
        .put("const", "FAILED");
    outcome.putObject("then").putObject("not").putArray("required").add("testingCommit");
    outcome.putObject("else").putArray("required").add("testingCommit");
  }

  private static void variant(ArrayNode variants, String verdict, List<String> fields) {
    final ObjectNode item = variants.addObject().put("type", "object")
        .put("additionalProperties", false);
    final ArrayNode required = item.putArray("required").add("goalId").add("verdict")
        .add("comment");
    final ObjectNode properties = item.putObject("properties");
    properties.putObject("goalId").put("type", "string");
    properties.putObject("verdict").put("const", verdict);
    properties.putObject("comment").put("$ref", "#/$defs/text");
    fields.forEach(field -> {
      required.add(field);
      properties.putObject(field).put("$ref", "#/$defs/text");
    });
  }

  static boolean present(String prompt, ReplyKind kind) {
    return (kind == ReplyKind.IMPLEMENTATION || kind == ReplyKind.MERGE)
        && prompt.startsWith(header(prompt, kind), prompt.indexOf("## Final reply ("));
  }

  static boolean legacy(String prompt) {
    return prompt.startsWith(header(LEGACY), prompt.indexOf("## Final reply ("));
  }

  private static String header(String prompt, ReplyKind kind) {
    if (kind == ReplyKind.MERGE || legacy(prompt)) {
      return header(kind == ReplyKind.MERGE ? MERGE : LEGACY);
    }
    if (prompt.startsWith(header(REMOVALS), prompt.indexOf("## Final reply ("))) {
      return header(REMOVALS);
    }
    if (prompt.startsWith(header(DIRECT), prompt.indexOf("## Final reply ("))) {
      return header(DIRECT);
    }
    if (prompt.startsWith(header(REVIEW), prompt.indexOf("## Final reply ("))) {
      return header(REVIEW);
    }
    return prompt.startsWith(header(PUBLICATION), prompt.indexOf("## Final reply ("))
        ? header(PUBLICATION) : header(IMPLEMENTATION);
  }

  private static String header(String version) {
    return "## Final reply (" + version + ")\n";
  }

  static JsonNode choices(JsonNode schema) {
    final ObjectNode pairs = ResponseContract.JSON.createObjectNode();
    for (final String path : List.of("/oneOf/1/properties/invalidatedGoals/items/oneOf",
        "/oneOf/0/properties/goalResults/items/properties/goalId/oneOf")) {
      schema.at(path).forEach(item -> pairs.set(item.required("const").asText(),
          item.required("description")));
    }
    return pairs;
  }

  public static Map<UUID, String> goals(String prompt, ReplyKind kind) {
    final String header = header(prompt, kind);
    final int start = prompt.indexOf(header) + header.length();
    final int end = prompt.indexOf('\n', start);
    try {
      final String line = prompt.substring(start, end < 0 ? prompt.length() : end);
      final JsonNode pairs = line.startsWith(CHOICES)
          ? ResponseContract.JSON.readTree(line.substring(CHOICES.length()))
          : choices(ResponseContract.JSON.readTree(line));
      final Map<UUID, String> goals = new LinkedHashMap<>();
      pairs.properties().forEach(entry ->
          goals.put(UUID.fromString(entry.getKey()), entry.getValue().textValue()));
      return goals;
    } catch (final JsonProcessingException e) {
      throw new IllegalArgumentException("Cannot read saved goal choices.", e);
    }
  }
}

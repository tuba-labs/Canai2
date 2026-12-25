package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.Error;
import com.networknt.schema.path.NodePath;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Select requirements from the rendered schema. Validator messages can echo arbitrary input. */
public record ReplyViolation(String contract, String code, String expected, String observed) {
  static ReplyViolation missing(String version) {
    return new ReplyViolation(version, "REPLY_MISSING", "One JSON object.", "Empty reply.");
  }

  static ReplyViolation malformed(String version, JsonLocation location) {
    final String position = location == null || location.getLineNr() < 1 ? ""
        : " at line " + location.getLineNr() + ", column " + location.getColumnNr();
    return new ReplyViolation(version, "REPLY_JSON_INVALID",
        "One JSON object with unique keys and no surrounding text.",
        "JSON parsing failed" + position + ".");
  }

  static ReplyViolation binding(String version) {
    return new ReplyViolation(version, "REPLY_VALUE_INVALID",
        "Valid domain values for the selected outcome.", "Reply failed domain validation.");
  }

  static ReplyViolation schema(String version, JsonNode schema, JsonNode reply,
      List<Error> errors) {
    if (reply.size() == 1 && reply.path("clarification").isTextual()) {
      return new ReplyViolation(version, "REPLY_SCHEMA_INVALID",
          "Instructions to resolve the ambiguity without inventing evidence.",
          "Correction needs clarification. Inspect the reply for the question.");
    }
    final List<String> outcomes = new ArrayList<>();
    int index = 0;
    for (final JsonNode variant : schema.path("oneOf")) {
      final String outcome = variant.at("/properties/outcome/const").asText();
      outcomes.add(outcome);
      if (outcome.equals(reply.path("outcome").asText())) {
        final String expected = requirements(outcome, variant, schema);
        return new ReplyViolation(version, "REPLY_SCHEMA_INVALID", expected,
            violations(variant, reply, errors, index, schema));
      }
      index++;
    }
    return new ReplyViolation(version, "REPLY_SCHEMA_INVALID", outcomes.isEmpty()
        ? "One object matching the response schema." : "One object with outcome in " + outcomes,
        !reply.isObject() ? "Expected an object, received " + reply.getNodeType()
            : reply.has("outcome") ? "Unrecognized outcome." : "Missing outcome.");
  }

  private static String requirements(String outcome, JsonNode variant, JsonNode schema) {
    final List<String> fields = new ArrayList<>();
    for (final JsonNode field : variant.path("required")) {
      final JsonNode definition = variant.path("properties").path(field.asText());
      final String ref = definition.path("$ref").asText();
      final JsonNode rule = ref.startsWith("#/$defs/") ? schema.at(ref.substring(1)) : definition;
      final String type = rule.path("type").asText();
      fields.add(field.asText() + (type.isEmpty() ? "" : " (" + type + ")"));
    }
    return outcome + " requires " + String.join(", ", fields) + " and no additional fields.";
  }

  private static void checkGoals(JsonNode schema, JsonNode reply, Set<String> issues) {
    final JsonNode choices = GoalContract.choices(schema);
    final Set<String> seen = new HashSet<>();
    int index = 0;
    for (final JsonNode item : reply.path("goalResults")) {
      final String id = item.path("goalId").asText();
      final String path = "goalResults[" + index++ + "].goalId";
      if (!choices.has(id)) {
        // Diagnostics can leave the board. Echo only ID-shaped values.
        issues.add(path + " unexpected ID" + (id.matches("[0-9a-fA-F-]{1,64}") ? " " + id : ""));
      } else if (!seen.add(id)) {
        issues.add(path + " duplicate ID " + id);
      }
    }
    choices.fieldNames().forEachRemaining(id -> {
      if (!seen.contains(id)) {
        issues.add("Missing goalId " + id);
      }
    });
  }

  private static String violations(JsonNode variant, JsonNode reply, List<Error> errors,
      int index, JsonNode schema) {
    final Set<String> issues = new TreeSet<>();
    if (variant.path("properties").has("goalResults")) {
      checkGoals(schema, reply, issues);
    }
    for (final JsonNode field : variant.path("required")) {
      if (!reply.has(field.asText())) {
        issues.add("Missing " + field.asText());
      }
    }
    final JsonNode properties = variant.path("properties");
    reply.fieldNames().forEachRemaining(name -> {
      if (!properties.has(name)) {
        issues.add("Unexpected field");
      }
    });
    for (final Error error : errors) {
      final NodePath rule = error.getEvaluationPath();
      if (rule.getNameCount() < 2 || !rule.getName(1).equals(Integer.toString(index))) {
        continue;
      }
      final NodePath path = error.getInstanceLocation();
      if (path.getNameCount() > 0 && properties.has(path.getName(0))) {
        final StringBuilder field = new StringBuilder(path.getName(0));
        for (int i = 1; i < path.getNameCount(); i++) {
          final String name = path.getName(i);
          if (name.matches("[0-9]+")) {
            field.append('[').append(name).append(']');
          } else if (schema.has(name) || schema.findValue(name) != null) {
            field.append('.').append(name);
          } else {
            break;
          }
        }
        issues.add(field + " failed " + error.getKeyword());
      }
    }
    return issues.isEmpty() ? "Outcome failed schema validation." : String.join(", ", issues);
  }
}

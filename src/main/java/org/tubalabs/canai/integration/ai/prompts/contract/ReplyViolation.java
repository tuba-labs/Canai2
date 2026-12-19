package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.Error;
import com.networknt.schema.path.NodePath;
import java.util.ArrayList;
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
    final List<String> outcomes = new ArrayList<>();
    int index = 0;
    for (final JsonNode variant : schema.path("oneOf")) {
      final String outcome = variant.at("/properties/outcome/const").asText();
      outcomes.add(outcome);
      if (outcome.equals(reply.path("outcome").asText())) {
        final String expected = requirements(outcome, variant, schema);
        return new ReplyViolation(version, "REPLY_SCHEMA_INVALID", expected,
            violations(variant, reply, errors, index));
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

  private static String violations(JsonNode variant, JsonNode reply, List<Error> errors,
      int index) {
    final Set<String> issues = new TreeSet<>();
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
        issues.add(path.getName(0) + " failed " + error.getKeyword());
      }
    }
    return issues.isEmpty() ? "Outcome failed schema validation." : String.join(", ", issues);
  }
}

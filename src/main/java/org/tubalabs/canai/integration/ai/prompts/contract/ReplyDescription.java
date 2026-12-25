package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.stream.Collectors;

/** A display projection only. Validation always uses the complete internal schema. */
final class ReplyDescription {
  private ReplyDescription() {
  }

  static String describe(JsonNode schema) {
    final StringBuilder text = new StringBuilder();
    final JsonNode results = schema.at("/oneOf/0/properties/goalResults");
    final JsonNode invalidated = schema.at("/oneOf/1/properties/invalidatedGoals");
    if (!results.isMissingNode() || !invalidated.isMissingNode()) {
      text.append(GoalContract.CHOICES).append(GoalContract.choices(schema)).append('\n');
    }
    text.append("JSON only. Required unless marked ?, no extra fields. ")
        .append("[] shows item type, | alternatives.\n").append(shape(schema));
    schema.path("$defs").properties().forEach(entry -> text.append('\n')
        .append(entry.getKey()).append(" = ").append(shape(entry.getValue())));
    if (results.has("items")) {
      text.append("\nResults = one per goalId above [")
          .append(alternatives(results.path("items").path("oneOf"))).append(']');
    }
    return text.toString();
  }

  private static String alternatives(JsonNode variants) {
    return variants.valueStream().map(ReplyDescription::shape).collect(Collectors.joining(" | "));
  }

  private static String shape(JsonNode rule) {
    if ("Question".equals(rule.path("title").asText())) {
      return "one typed object per question {question:nonblank Markdown, "
          + "type:CHOICE (one of 2+ options)|BOOLEAN (Yes/No)|RGB (#RRGGBB)|DATE (YYYY-MM-DD)"
          + "|INTEGER (whole number)|TEXT (free text), options?:[distinct trimmed single-line "
          + "strings excluding skips] required for CHOICE, optional editable suggestions for "
          + "TEXT/INTEGER only, recommendation?:exact value string (CHOICE must match an option, "
          + "TEXT justified editable default)}";
    }
    if (rule.has("$ref")) {
      return rule.path("$ref").asText().substring("#/$defs/".length());
    }
    if (rule.has("const")) {
      return rule.path("const").toString();
    }
    if (rule.has("enum")) {
      return rule.path("enum").valueStream().map(JsonNode::toString)
          .collect(Collectors.joining("|"));
    }
    final List<String> parts = new ArrayList<>();
    if (rule.has("properties") || rule.has("required")) {
      parts.add(fields(rule));
    } else if (rule.path("additionalProperties").isObject()) {
      final String key = rule.has("propertyNames") ? shape(rule.path("propertyNames")) : "string";
      parts.add("{" + key + " -> " + shape(rule.path("additionalProperties")) + "}");
    } else if (rule.has("items") || rule.path("type").asText().equals("array")) {
      parts.add("[" + shape(rule.path("items")) + "]"
          + (rule.path("uniqueItems").asBoolean() ? " distinct" : ""));
    } else if (rule.has("type") || rule.has("pattern")) {
      parts.add(scalar(rule));
    }
    bounds(rule, parts);
    if (rule.has("contains")) {
      parts.add("contains " + shape(rule.path("contains")));
    }
    for (final String key : List.of("oneOf", "anyOf")) {
      if (rule.has(key)) {
        parts.add((key.equals("anyOf") ? "at least one " : "")
            + "(" + alternatives(rule.path(key)) + ")");
      }
    }
    rule.path("allOf").forEach(child -> parts.add(shape(child)));
    if (rule.has("not")) {
      parts.add("forbid " + shape(rule.path("not")));
    }
    if (rule.has("if")) {
      parts.add("if " + shape(rule.path("if")) + " then " + shape(rule.path("then"))
          + (rule.has("else") ? " else " + shape(rule.path("else")) : ""));
    }
    return String.join(" ", parts);
  }

  private static String fields(JsonNode rule) {
    final List<String> required = rule.path("required").valueStream().map(JsonNode::asText)
        .toList();
    final JsonNode properties = rule.path("properties");
    final StringJoiner fields = new StringJoiner(", ", "{", "}");
    properties.properties().forEach(entry -> {
      final String key = entry.getKey();
      final JsonNode value = entry.getValue();
      final boolean optional = rule.has("type") && !required.contains(key);
      final String type = switch (key) {
        case "goalResults" -> value.has("items") ? "Results" : shape(value);
        case "invalidatedGoals" -> value.has("items") ? "[distinct goalId above]" : shape(value);
        default -> shape(value);
      };
      fields.add(key + (optional ? "?" : "") + ":" + type);
    });
    required.stream().filter(key -> !properties.has(key)).forEach(fields::add);
    return fields.toString();
  }

  private static String scalar(JsonNode rule) {
    final String pattern = rule.path("pattern").asText();
    if (rule.path("format").asText().equals("uuid")
        || pattern.contains("{8}(-") && pattern.endsWith("{12}$")) {
      return "UUID";
    }
    if (pattern.contains("[0-9a-f]{40}")) {
      return "full Git hash";
    }
    if (pattern.equals("\\S")) {
      return "nonblank string";
    }
    final JsonNode type = rule.path("type");
    final String name = type.isArray() ? type.valueStream().map(JsonNode::asText)
        .collect(Collectors.joining("|")) : type.asText("string");
    return pattern.isEmpty() ? name : name + " matching /" + pattern + "/";
  }

  private static void bounds(JsonNode rule, List<String> parts) {
    for (final String field : List.of("minLength", "maxLength", "minimum", "maximum",
        "minItems", "maxItems", "maxProperties")) {
      if (rule.has(field)) {
        parts.add(field + "=" + rule.path(field));
      }
    }
  }
}

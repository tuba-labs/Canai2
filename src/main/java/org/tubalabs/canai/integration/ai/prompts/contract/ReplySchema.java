package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.core.io.ClassPathResource;

/** A bundled reply schema and its examples for the prompt editor. */
record ReplySchema(ObjectNode json, List<String> examples) {
  static ReplySchema read(String version) throws IOException {
    final ClassPathResource file = new ClassPathResource("prompts/contracts/" + version + ".json");
    try (final InputStream input = file.getInputStream()) {
      final ObjectNode schema = ResponseContract.JSON.readValue(input, ObjectNode.class);
      final List<String> examples = new ArrayList<>();
      schema.required("examples").forEach(example -> examples.add(example.toPrettyString()));
      schema.remove("examples");
      return new ReplySchema(schema, List.copyOf(examples));
    }
  }

  ReplySchema withUsage() {
    final ObjectNode updated = json.deepCopy();
    updated.withArray("oneOf").forEach(outcome -> ((ObjectNode) outcome)
        .withObject("/properties").putObject("usedKnowledge").put("type", "array")
        .put("uniqueItems", true).putObject("items").put("type", "string")
        .put("pattern", "^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$"));
    return new ReplySchema(updated, examples);
  }

  ReplySchema withQuestionItems(ReplySchema items) {
    final ObjectNode updated = json.deepCopy();
    updated.withObject("/properties/questions").set("items", items.json);
    return new ReplySchema(updated, examples);
  }

  ReplySchema withWorkflowOutcomes(ReplySchema... outcomes) {
    if (!json.has("oneOf")) {
      return this;
    }
    final ObjectNode combined = json.deepCopy();
    Arrays.stream(outcomes).forEach(schema -> combined.withArray("oneOf").add(schema.json));
    final List<String> replies = Stream.concat(Stream.of(this), Arrays.stream(outcomes))
        .flatMap(source -> source.examples.stream()).toList();
    return new ReplySchema(combined, replies);
  }
}

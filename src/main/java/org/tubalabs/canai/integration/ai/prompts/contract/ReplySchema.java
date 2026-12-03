package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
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

  ReplySchema withWorkflowOutcomes(ReplySchema questions, ReplySchema failure) {
    if (!json.has("oneOf")) {
      return this;
    }
    final ObjectNode combined = json.deepCopy();
    combined.withArray("oneOf").add(questions.json).add(failure.json);
    final List<String> replies = Stream.of(this, questions, failure)
        .flatMap(source -> source.examples.stream()).toList();
    return new ReplySchema(combined, replies);
  }
}

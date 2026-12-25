package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Single-turn operations with domain-specific binding and evidence checks. */
public enum DirectReply {
  EDIT("draft-edit-v1"),
  REVIEW("draft-review-v1"),
  DISCOVERY("compatibility-v1", "INSTRUCTION", "CONFLICT", "OVERLAP"),
  COMPATIBILITY("compatibility-v1"),
  PRICING("model-pricing-v1"),
  REGRESSION("candidate-regression-v1");

  private final String format;
  private final Schema validator;

  DirectReply(String version, String... findings) {
    try {
      final ObjectNode schema = ReplySchema.read(version).json();
      if (findings.length > 0) {
        schema.withObject("/properties/sections/items/properties/kind")
            .set("enum", ResponseContract.JSON.valueToTree(findings));
      }
      validator = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
          .getSchema(schema);
      format = "## Final reply (" + version + ")\n" + ReplyDescription.describe(schema) + "\n";
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  public String format() {
    return format;
  }

  public JsonNode check(String raw) throws JsonProcessingException {
    final JsonNode reply = ResponseContract.JSON.readTree(raw);
    if (!validator.validate(reply).isEmpty()) {
      throw new IllegalArgumentException("Invalid " + name() + " reply.");
    }
    return reply;
  }
}

package org.tubalabs.canai.app.settings.pricing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import org.tubalabs.canai.app.settings.ModelPricingDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.DirectReply;

public record RateSuggestion(ModelPricingDbo rates, String source) {
  static RateSuggestion parse(ObjectMapper json, String reply, String harness, String model)
      throws JsonProcessingException {
    DirectReply.PRICING.check(reply);
    final JsonNode data = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(reply);
    if (data == null || data.size() != 6 || !harness.equals(data.path("harness").textValue())
        || !model.equals(data.path("model").textValue())) {
      throw new IllegalArgumentException("No pricing for the selected model.");
    }
    final URI source = URI.create(text(data, "source"));
    if (!"https".equals(source.getScheme()) || source.getHost() == null
        || source.getUserInfo() != null) {
      throw new IllegalArgumentException("Missing pricing source.");
    }
    return new RateSuggestion(new ModelPricingDbo(harness, model, text(data, "input"),
        text(data, "cached"), text(data, "output")), source.toString());
  }

  private static String text(JsonNode data, String field) {
    if (!data.path(field).isTextual()) {
      throw new IllegalArgumentException("Invalid pricing field.");
    }
    return data.path(field).textValue();
  }
}

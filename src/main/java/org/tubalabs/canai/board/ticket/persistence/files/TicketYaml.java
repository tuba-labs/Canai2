package org.tubalabs.canai.board.ticket.persistence.files;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

public final class TicketYaml {
  private static final YAMLMapper YAML = RepositoryYaml.builder()
      .addHandler(new StoredTicketTypes())
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
      .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
      .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
      .disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
      .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
      .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
      .withCoercionConfig(LogicalType.Textual, config -> config
          .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
          .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
          .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
      .addModule(new JavaTimeModule())
      .addModule(new SimpleModule().addDeserializer(UUID.class, new CanonicalUuid()))
      .build();

  private TicketYaml() {
  }

  public static <T> T read(RepositoryFiles files, Path path, Class<T> type) throws IOException {
    if (type == TicketMergeDbo.class) {
      final ObjectNode fields = read(files, path, ObjectNode.class);
      // Receipts written before review-only handoffs always represent ordinary merges.
      if (!fields.has("reviewOnly")) {
        fields.put("reviewOnly", false);
      }
      return bind(fields, type);
    }
    try (final InputStream input = files.input(path)) {
      final T result = YAML.readValue(input, type);
      if (result == null) {
        throw new IOException("Expected a YAML mapping in " + path);
      }
      return result;
    }
  }

  static <T> T decode(String metadata, Class<T> type) throws IOException {
    final T result = YAML.readValue(metadata, type);
    if (result == null) {
      throw new IOException("Expected ticket metadata");
    }
    return result;
  }

  static String category(String metadata) throws IOException {
    return YAML.readValue(metadata, ObjectNode.class).path("categoryId").asText();
  }

  static String type(String header) throws IOException {
    return YAML.readValue(header, ObjectNode.class).path("type").asText();
  }

  public static byte[] bytes(Object value) throws IOException {
    return YAML.writeValueAsBytes(value);
  }

  public static ObjectNode fields(Object value) {
    return YAML.valueToTree(value);
  }

  public static <T> T bind(ObjectNode fields, Class<T> type) throws IOException {
    return YAML.treeToValue(fields, type);
  }

  private static final class CanonicalUuid extends JsonDeserializer<UUID> {
    @Override
    public UUID deserialize(JsonParser parser, DeserializationContext context) throws IOException {
      if (!parser.hasToken(JsonToken.VALUE_STRING)) {
        return context.reportInputMismatch(UUID.class, "Expected a UUID string.");
      }
      return TicketFields.uuid(parser.getText());
    }
  }
}

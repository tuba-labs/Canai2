package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.experimental.Accessors;

public final class ResponseContract {
  static final JsonMapper JSON = JsonMapper.builder().addModule(new Jdk8Module())
      .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
  private static final JsonSchemaFactory FACTORY =
      JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
  private final ReplyKind kind;
  @Getter
  @Accessors(fluent = true)
  private final String version;
  @Getter
  @Accessors(fluent = true)
  private final String schema;
  private final JsonSchema validator;

  ResponseContract(ReplyKind kind, String version, JsonNode schema) {
    this.kind = kind;
    this.version = version;
    this.schema = schema.toString();
    validator = FACTORY.getSchema(schema);
  }

  public PromptReply validate(String supplied) {
    if (supplied == null || supplied.isBlank()) {
      throw new InvalidPromptReplyException("Missing reply for " + version);
    }
    try {
      final JsonNode reply = JSON.readTree(supplied);
      final Set<ValidationMessage> errors = validator.validate(reply);
      if (!errors.isEmpty()) {
        throw new InvalidPromptReplyException(version + " reply: " + errors.stream()
            .map(ValidationMessage::getMessage).sorted().collect(Collectors.joining(", ")));
      }
      if (version.equals("implementation-v1")) {
        reply.path("proposedMemories").forEach(item -> ((ObjectNode) item).put("operation",
            "create"));
      }
      return JSON.treeToValue(reply, resultType(reply.path("outcome").asText()));
    } catch (final JsonProcessingException e) {
      throw new InvalidPromptReplyException("Invalid " + version + " reply: "
          + e.getOriginalMessage(), e);
    }
  }

  private Class<? extends PromptReply> resultType(String outcome) {
    return switch (outcome) {
      case "needs_input" -> PromptReply.Questions.class;
      case "failed", "build_conflict" -> PromptReply.Failure.class;
      default -> switch (kind) {
        case REWRITE -> PromptReply.Rewrite.class;
        case CATEGORY -> PromptReply.Category.class;
        case INVESTIGATION -> PromptReply.Answer.class;
        case INVESTIGATION_TO_TICKETS -> PromptReply.Proposals.class;
        case DESIGN -> PromptReply.Design.class;
        case IMPLEMENTATION -> PromptReply.Implementation.class;
        case MERGE, REVERT -> PromptReply.GitChange.class;
        case CANCEL -> PromptReply.Cancellation.class;
        case RELEASE_CANDIDATE -> PromptReply.ReleaseCandidate.class;
      };
    };
  }
}

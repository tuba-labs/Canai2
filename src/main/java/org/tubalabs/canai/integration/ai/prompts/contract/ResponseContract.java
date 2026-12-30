package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.List;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.experimental.Accessors;

public final class ResponseContract {
  static final JsonMapper JSON = JsonMapper.builder().addModule(new Jdk8Module())
      .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
  private static final SchemaRegistry FACTORY =
      SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
  private final ReplyKind kind;
  @Getter
  @Accessors(fluent = true)
  private final String version;
  @Getter
  @Accessors(fluent = true)
  private final String schema;
  private final Schema validator;
  private final JsonNode requirements;

  /** The exact schema and reply decoder selected before an application handover. */
  public record Snapshot(ReplyKind kind, String version, JsonNode definition) {
    public ResponseContract restore() {
      return new ResponseContract(kind, version, definition);
    }
  }

  public Snapshot snapshot() {
    return new Snapshot(kind, version, requirements.deepCopy());
  }

  ResponseContract(ReplyKind kind, String version, JsonNode schema) {
    this.kind = kind;
    this.version = version;
    this.schema = schema.toString();
    requirements = schema;
    validator = FACTORY.getSchema(schema);
  }

  public String description() {
    final String shape = compactSchema();
    final JsonNode fields = requirements.at("/oneOf/0/properties");
    if (fields.has("testingCommit") && fields.has("source") && fields.has("target")) {
      return shape + "\nFull commit IDs: source = merged ticket tip, "
          + "target = pre-merge testing tip (first parent), testingCommit = published merge.";
    }
    return shape;
  }

  // Saved prompts before the Git field definitions have the same complete shape.
  String compactSchema() {
    return ReplyDescription.describe(requirements);
  }

  public boolean sequential() {
    return version.startsWith("sequential-");
  }

  ObjectNode definition() {
    return requirements.deepCopy();
  }

  /** Check the same goal IDs and evidence before allowing a testing branch write. */
  public boolean permitsPublication(List<?> results) {
    final JsonNode properties = requirements.at("/oneOf/0/properties");
    if (!properties.has("testingCommit")) {
      return false;
    }
    if (!properties.has("goalResults")) {
      return results.isEmpty();
    }
    final ObjectNode goals = properties.path("goalResults").deepCopy();
    goals.set("$defs", requirements.required("$defs"));
    final JsonNode supplied = JSON.valueToTree(results);
    return FACTORY.getSchema(goals).validate(supplied).isEmpty()
        && supplied.findValuesAsText("verdict").stream().noneMatch("FAILED"::equals);
  }

  public PromptReply validateCorrection(String original, String replacement) {
    return CorrectionEvidence.validate(this, original, replacement);
  }

  public PromptReply validate(String supplied) {
    if (supplied == null || supplied.isBlank()) {
      throw new InvalidPromptReplyException("Missing reply for " + version,
          ReplyViolation.missing(version), null);
    }
    JsonNode reply = null;
    try {
      reply = JSON.readTree(supplied);
      // Optional telemetry is parsed independently and cannot invalidate workflow results.
      if (reply instanceof ObjectNode object
          && requirements.at("/oneOf/0/properties").has("usedKnowledge")) {
        object.remove("usedKnowledge");
      }
      KnowledgeSuggestions.filter(version, reply);
      final List<com.networknt.schema.Error> errors = validator.validate(reply);
      if (!errors.isEmpty()) {
        throw new InvalidPromptReplyException(version + " reply: " + errors.stream()
            .map(error -> error.getMessage()).sorted().collect(Collectors.joining(", ")),
            ReplyViolation.schema(version, requirements, reply, errors), null);
      }
      if (kind == ReplyKind.IMPLEMENTATION || kind == ReplyKind.DREAMING) {
        KnowledgeSuggestions.stripEvidence(reply);
      }
      if (kind == ReplyKind.IMPLEMENTATION && reply instanceof ObjectNode object) {
        HistoricalImplementation.normalize(version, object);
      }
      if (version.equals("implementation-v1")) {
        reply.path("proposedMemories").forEach(item -> ((ObjectNode) item).put("operation",
            "create"));
      }
      return JSON.treeToValue(reply, resultType(reply.path("outcome").asText()));
    } catch (final JsonProcessingException e) {
      throw new InvalidPromptReplyException("Invalid " + version + " reply: "
          + e.getOriginalMessage(), reply == null
              ? ReplyViolation.malformed(version, e.getLocation())
              : ReplyViolation.binding(version), e);
    }
  }

  private Class<? extends PromptReply> resultType(String outcome) {
    return switch (outcome) {
      case "needs_input" -> PromptReply.Questions.class;
      case "failed", "build_conflict" -> PromptReply.Failure.class;
      default -> switch (kind) {
        case REWRITE -> PromptReply.Rewrite.class;
        case DREAM_UPDATE -> PromptReply.DreamUpdate.class;
        case CODE_HEALTH -> PromptReply.Health.class;
        case DREAMING -> PromptReply.Dream.class;
        case FACT -> PromptReply.Fact.class;
        case FACT_SPLIT -> PromptReply.Facts.class;
        case SUMMARY -> PromptReply.Summary.class;
        case KNOWLEDGE_AUDIT -> PromptReply.Audit.class;
        case PRODUCT_DISCOVERY -> PromptReply.Products.class;
        case CATEGORY -> PromptReply.Category.class;
        case CATEGORY_DISCOVERY -> PromptReply.Discovery.class;
        case INSTRUCTION_DRAFT -> PromptReply.Instructions.class;
        case CLASSIFICATION -> PromptReply.Classification.class;
        case INVESTIGATION, INVESTIGATION_CHAT, TICKET_DRAFTS, BACKLOG_PLAN ->
            PromptReply.Answer.class;
        case CREATION_BATCH, BACKLOG_EDITS -> PromptReply.Batch.class;
        case INVESTIGATION_INTERVIEW -> PromptReply.Interview.class;
        case YOLO_PLAN -> PromptReply.YoloPlan.class;
        case YOLO_EXECUTE -> PromptReply.YoloResult.class;
        case MAINTENANCE_PLAN -> PromptReply.MaintenancePlan.class;
        case MAINTENANCE_EXECUTE -> PromptReply.MaintenanceExecution.class;
        case MAINTENANCE_VERIFY -> PromptReply.MaintenanceVerification.class;
        case DESIGN -> PromptReply.Design.class;
        case TEST_FEATURE -> PromptReply.FeatureReport.class;
        case IMPLEMENTATION -> sequential()
            ? PromptReply.Sequential.class : PromptReply.Implementation.class;
        case MERGE, REVERT -> PromptReply.GitChange.class;
        case CANCEL -> PromptReply.Cancellation.class;
        case REPAIR -> PromptReply.Repair.class;
        case RELEASE_CANDIDATE -> PromptReply.ReleaseCandidate.class;
      };
    };
  }
}

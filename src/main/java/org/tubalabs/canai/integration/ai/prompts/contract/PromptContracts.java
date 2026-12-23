package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Builds self-contained contracts. Dynamic choices belong to a single rendered request. */
@Component
public final class PromptContracts {
  private final Map<ReplyKind, ReplySchema> schemas = new EnumMap<>(ReplyKind.class);
  private final Map<ReplyKind, ResponseContract> fixed = new EnumMap<>(ReplyKind.class);

  private final Map<ReplyKind, ReplySchema> beforeRecommendations = new EnumMap<>(ReplyKind.class);
  private final Map<ReplyKind, ReplySchema> textOnly = new EnumMap<>(ReplyKind.class);
  private final List<ResponseContract> previousImplementations;
  private final Map<ReplyKind, ResponseContract> beforeUsage = new EnumMap<>(ReplyKind.class);
  private final ReplySchema implementationV9;
  private final ReplySchema implementationV10;
  private final ResponseContract dreamingV1;
  private final ResponseContract dreamingV2;
  private final ResponseContract discoveryV1;
  private final ResponseContract mergeV1;
  private final ResponseContract microV1;
  private final ResponseContract discovery;
  private final ReplySchema investigation;
  private final ResponseContract discussion;
  private final ResponseContract creationPlan;
  private final ReplySchema categoryChange;

  public PromptContracts() throws IOException {
    creationPlan = new ResponseContract(ReplyKind.INVESTIGATION, "creation-plan-v1",
        ReplySchema.read("creation-plan-v1").json());
    categoryChange = ReplySchema.read("category-change-v1");
    investigation = ReplySchema.read("investigation-v2");
    discussion = new ResponseContract(ReplyKind.INVESTIGATION, "investigation-v2",
        investigation.json());
    final ReplySchema questions = ReplySchema.read("questions-v1");
    final ReplySchema failure = ReplySchema.read("failure-v1");
    final ReplySchema typed = questions.withQuestionItems(ReplySchema.read("question-v2"));
    final ReplySchema items = ReplySchema.read("question-v3");
    final ReplySchema recommended = questions.withQuestionItems(items);
    dreamingV1 = new ResponseContract(ReplyKind.DREAMING, "dreaming-v1",
        ReplySchema.read("dreaming-v1").json());
    implementationV10 = ReplySchema.read("implementation-v10").withWorkflowOutcomes(typed, failure);
    dreamingV2 = new ResponseContract(ReplyKind.DREAMING, "dreaming-v2",
        ReplySchema.read("dreaming-v2").withWorkflowOutcomes(typed, failure).json());
    discovery = new ResponseContract(ReplyKind.DREAMING, "deep-dream-v2",
        ReplySchema.read("deep-dream-v2").withWorkflowOutcomes(typed, failure).json());
    discoveryV1 = new ResponseContract(ReplyKind.DREAMING, "deep-dream-v1",
        ReplySchema.read("deep-dream-v1").withWorkflowOutcomes(typed, failure).json());
    implementationV9 = ReplySchema.read("implementation-v9")
        .withWorkflowOutcomes(questions, failure);
    previousImplementations = List.of(
        new ResponseContract(ReplyKind.IMPLEMENTATION, "implementation-v9",
            implementationV9.json()),
        previousImplementation("implementation-v8", questions, failure),
        previousImplementation("implementation-v7", questions, failure),
        previousImplementation("implementation-v6", questions, failure),
        previousImplementation("implementation-v5", questions, failure),
        previousImplementation("implementation-v4", questions, failure),
        previousImplementation("implementation-v3", questions, failure),
        previousImplementation("implementation-v2", questions, failure),
        previousImplementation("implementation-v1", questions, failure));
    microV1 = new ResponseContract(ReplyKind.MICRO_IMPLEMENTATION, "micro-implementation-v1",
        ReplySchema.read("micro-implementation-v1")
            .withWorkflowOutcomes(questions, failure).json());
    mergeV1 = new ResponseContract(ReplyKind.MERGE, "merge-v1",
        ReplySchema.read("merge-v1").withWorkflowOutcomes(questions, failure).json());
    for (final ReplyKind kind : ReplyKind.values()) {
      final ReplySchema bundled = ReplySchema.read(version(kind));
      if (bundled.json().has("oneOf") && kind != ReplyKind.CANCEL) {
        textOnly.put(kind, bundled.withWorkflowOutcomes(questions, failure));
      }
      final ReplySchema schema = switch (kind) {
        case CANCEL -> bundled.withWorkflowOutcomes(failure);
        case INVESTIGATION_INTERVIEW -> bundled.withQuestionItems(items);
        default -> bundled.withWorkflowOutcomes(recommended, failure);
      };
      final boolean usage = kind == ReplyKind.DESIGN || kind == ReplyKind.IMPLEMENTATION
          || kind == ReplyKind.MICRO_IMPLEMENTATION;
      if (usage) {
        beforeUsage.put(kind, contract(kind, bundled.withWorkflowOutcomes(typed, failure).json()));
      }
      if (textOnly.containsKey(kind)) {
        final ReplySchema previous = bundled.withWorkflowOutcomes(typed, failure);
        beforeRecommendations.put(kind, usage ? previous.withUsage() : previous);
      }
      schemas.put(kind, usage ? schema.withUsage() : schema);
      if (kind != ReplyKind.REWRITE && kind != ReplyKind.CATEGORY
          && kind != ReplyKind.CLASSIFICATION && kind != ReplyKind.INVESTIGATION_TO_TICKETS) {
        fixed.put(kind, contract(kind, schemas.get(kind).json()));
      }
    }
  }

  public ResponseContract forGoals(ReplyKind kind, Map<UUID, String> goals) {
    return GoalContract.build(kind, schemas.get(kind).json().deepCopy(), goals);
  }

  public ResponseContract creationPlan() {
    return creationPlan;
  }

  public ResponseContract discussion(boolean allowRequests) {
    return allowRequests ? discussion : fixed.get(ReplyKind.INVESTIGATION);
  }

  public ResponseContract categoryDiscussion(boolean knowledge) {
    final ObjectNode schema = (knowledge ? investigation : schemas.get(ReplyKind.INVESTIGATION))
        .json().deepCopy();
    final ObjectNode change = categoryChange.json().deepCopy();
    if (!knowledge) {
      change.withObject("/properties/action").putArray("enum").add("EDIT");
    }
    schema.withObject("/properties").set("categoryChange", change);
    return new ResponseContract(ReplyKind.INVESTIGATION, "category-discussion-v1", schema);
  }

  public Preview discussionPreview() {
    return new Preview(discussion.version(), investigation.json().toPrettyString(),
        investigation.examples());
  }

  public ResponseContract discovery() {
    return discovery;
  }

  public ResponseContract forFact(int maximum) {
    final ObjectNode schema = schemas.get(ReplyKind.FACT).json().deepCopy();
    schema.withObject("/properties/fact").put("maxLength", maximum);
    return contract(ReplyKind.FACT, schema);
  }

  public ResponseContract forRequest(ReplyKind kind, List<PromptEngineChoice> engines,
      List<String> categories) {
    return forRequest(kind, engines, categories, false);
  }

  public ResponseContract forRequest(ReplyKind kind, List<PromptEngineChoice> engines,
      List<String> categories, boolean yolo) {
    if (fixed.containsKey(kind)) {
      return fixed.get(kind);
    }
    final ObjectNode schema = schemas.get(kind).json().deepCopy();
    if (kind == ReplyKind.REWRITE || kind == ReplyKind.INVESTIGATION_TO_TICKETS) {
      if (engines.isEmpty()) {
        throw new IllegalArgumentException("Ticket rewrite requires an available engine choice.");
      }
      schema.withObject("/$defs/engine").set("enum", ResponseContract.JSON.valueToTree(engines));
      if (kind == ReplyKind.INVESTIGATION_TO_TICKETS && !yolo) {
        schema.withObject("/properties/tickets/items/properties/work/properties/type")
            .putArray("enum").add("IMPLEMENTATION").add("MICRO_IMPLEMENTATION").add("MAINTENANCE");
      }
    } else if (kind == ReplyKind.CLASSIFICATION) {
      final ObjectNode choices = schema.withObject("/properties/categories");
      if (categories.isEmpty()) {
        choices.put("maxItems", 0);
      } else {
        choices.withObject("/items").set("enum", ResponseContract.JSON.valueToTree(categories));
      }
    } else {
      final ArrayNode choices = schema.withObject("/properties/existingCategory").putArray("enum");
      categories.forEach(choices::add);
      choices.addNull();
    }
    return contract(kind, schema);
  }

  /** Validate recovered replies against the contract included in the saved prompt. */
  public ResponseContract forSavedWorkflow(ReplyKind kind, String prompt) {
    if (kind == ReplyKind.DREAMING && matches(prompt, dreamingV2)) {
      return dreamingV2;
    }
    if (kind == ReplyKind.DREAMING && matches(prompt, discoveryV1)) {
      return discoveryV1;
    }
    if (kind == ReplyKind.DREAMING && matches(prompt, discovery)) {
      return discovery;
    }
    if (kind == ReplyKind.DREAMING && matches(prompt, dreamingV1)) {
      return dreamingV1;
    }
    if (beforeUsage.containsKey(kind) && matches(prompt, beforeUsage.get(kind))) {
      return beforeUsage.get(kind);
    }
    final ReplySchema typed = beforeRecommendations.get(kind);
    if (typed != null && matches(prompt, version(kind), typed.json().toString())) {
      return contract(kind, typed.json());
    }
    final ReplySchema previousSchema = textOnly.get(kind);
    if (previousSchema != null && matches(prompt, version(kind), previousSchema.json().toString())) {
      return contract(kind, previousSchema.json());
    }
    // Publication and goal verification independently used the v10 header.
    // Match the fixed publication schema before trying the historical v9 + goals shape.
    if (kind == ReplyKind.IMPLEMENTATION && matches(prompt, fixed.get(kind))) {
      return fixed.get(kind);
    }
    if (GoalContract.present(prompt, kind)) {
      final Map<UUID, String> goals = GoalContract.goals(prompt, kind);
      final boolean legacy = kind == ReplyKind.IMPLEMENTATION && GoalContract.legacy(prompt);
      final ResponseContract contract = legacy
          ? GoalContract.build(kind, implementationV9.json().deepCopy(), goals)
          : forGoals(kind, goals);
      if (matches(prompt, contract)) {
        return contract;
      }
      if (kind == ReplyKind.IMPLEMENTATION && !legacy) {
        final ResponseContract historical = GoalContract.build(kind,
            implementationV10.json().deepCopy(), goals);
        if (matches(prompt, historical)) {
          return historical;
        }
      }
      final ResponseContract prior = GoalContract.build(kind, typed.json().deepCopy(), goals);
      if (matches(prompt, prior)) {
        return prior;
      }
      final ResponseContract previous = GoalContract.build(kind,
          previousSchema.json().deepCopy(), goals);
      if (matches(prompt, previous)) {
        return previous;
      }
      throw new IllegalArgumentException("Saved goal contract has changed.");
    }
    if (kind == ReplyKind.IMPLEMENTATION) {
      for (final ResponseContract previous : previousImplementations) {
        if (matches(prompt, previous)) {
          return previous;
        }
      }
    }
    if (kind == ReplyKind.MICRO_IMPLEMENTATION && matches(prompt, microV1)) {
      return microV1;
    }
    if (kind == ReplyKind.MERGE && matches(prompt, mergeV1)) {
      return mergeV1;
    }
    return forRequest(kind, List.of(), List.of());
  }

  private static ResponseContract previousImplementation(String version, ReplySchema questions,
      ReplySchema failure) throws IOException {
    return new ResponseContract(ReplyKind.IMPLEMENTATION, version,
        ReplySchema.read(version).withWorkflowOutcomes(questions, failure).json());
  }

  private static boolean matches(String prompt, ResponseContract contract) {
    return matches(prompt, contract.version(), contract.schema());
  }

  private static boolean matches(String prompt, String version, String schema) {
    final String header = "## Final reply (";
    final int start = prompt.indexOf(header);
    if (start >= 0) {
      return prompt.startsWith(header + version + ")\n" + schema, start);
    }
    return prompt.endsWith("Return one JSON object matching " + version + ".\n" + schema);
  }

  /** The response format before a request supplies its permitted engines or categories. */
  public Preview preview(ReplyKind kind) {
    final ReplySchema schema = schemas.get(kind);
    return new Preview(version(kind), schema.json().toPrettyString(), schema.examples());
  }

  private static ResponseContract contract(ReplyKind kind, ObjectNode schema) {
    return new ResponseContract(kind, version(kind), schema);
  }

  private static String version(ReplyKind kind) {
    final String suffix = switch (kind) {
      case REWRITE, MERGE, MICRO_IMPLEMENTATION -> "-v2";
      case INVESTIGATION_TO_TICKETS, DREAMING -> "-v3";
      case IMPLEMENTATION -> "-v10";
      default -> "-v1";
    };
    return kind.name().toLowerCase(Locale.ROOT).replace('_', '-') + suffix;
  }

  public record Preview(String version, String schema, List<String> examples) {
    public Preview {
      examples = List.copyOf(examples);
    }
  }
}

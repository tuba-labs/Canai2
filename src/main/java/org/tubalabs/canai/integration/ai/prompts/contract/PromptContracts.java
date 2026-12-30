package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Builds self-contained contracts. Dynamic choices belong to a single rendered request. */
@Component
public final class PromptContracts {
  private final Map<ReplyKind, ReplySchema> schemas = new EnumMap<>(ReplyKind.class);
  private final Map<ReplyKind, ResponseContract> fixed = new EnumMap<>(ReplyKind.class);

  private final Map<ReplyKind, ResponseContract> originalRecommendations =
      new EnumMap<>(ReplyKind.class);
  private final Map<ReplyKind, ReplySchema> beforeRecommendations = new EnumMap<>(ReplyKind.class);
  private final Map<ReplyKind, ReplySchema> textOnly = new EnumMap<>(ReplyKind.class);
  private final List<ResponseContract> previousImplementations;
  private final Map<ReplyKind, ResponseContract> beforeUsage = new EnumMap<>(ReplyKind.class);
  private final ReplySchema implementationV9;
  private final List<ReplySchema> publicationSchemas;
  private final List<ResponseContract> previousDreams;
  private final ResponseContract mergeV1;
  private final ResponseContract discovery;
  private final ResponseContract sequential;
  private final ResponseContract sequentialV1;
  private final ResponseContract sequentialV2;
  private final ReplySchema implementationV12;
  private final ReplySchema implementationV15;
  private final ReplySchema categoryChange;
  private final ReplySchema knowledgeRequest;

  public PromptContracts() throws IOException {
    knowledgeRequest = ReplySchema.read("knowledge-request-v1");
    categoryChange = ReplySchema.read("category-change-v1");
    final ReplySchema questions = ReplySchema.read("questions-v1");
    final ReplySchema failure = ReplySchema.read("failure-v1");
    final ReplySchema typed = questions.withQuestionItems(ReplySchema.read("question-v2"));
    final ReplySchema original = ReplySchema.read("question-v3-original");
    final ReplySchema recommended = questions.withQuestionItems(original);
    final ReplySchema items = ReplySchema.read("question-v3");
    final ReplySchema current = questions.withQuestionItems(items);
    implementationV15 = ReplySchema.read("implementation-v15")
        .withWorkflowOutcomes(recommended, failure).withUsage();
    implementationV12 = ReplySchema.read("implementation-v12")
        .withWorkflowOutcomes(recommended, failure).withUsage();
    sequential = new ResponseContract(ReplyKind.IMPLEMENTATION, "sequential-v3",
        ReplySchema.read("sequential-v3").withWorkflowOutcomes(current, failure)
            .withUsage().json());
    sequentialV2 = new ResponseContract(ReplyKind.IMPLEMENTATION, "sequential-v2",
        ReplySchema.read("sequential-v2").withWorkflowOutcomes(recommended, failure)
            .withUsage().json());
    sequentialV1 = new ResponseContract(ReplyKind.IMPLEMENTATION, "sequential-v1",
        ReplySchema.read("sequential-v1").withWorkflowOutcomes(recommended, failure)
            .withUsage().json());
    previousDreams = List.of(dreamContract("dreaming-v1"), dreamContract("dreaming-v2"),
        dreamContract("dreaming-v3"), dreamContract("deep-dream-v1"),
        dreamContract("deep-dream-v2"), dreamContract("dreaming-v4"),
        dreamContract("deep-dream-v3"));
    discovery = dreamContract("deep-dream-v4");
    final ReplySchema publication = ReplySchema.read("implementation-v10");
    final ReplySchema first = publication.withWorkflowOutcomes(typed, failure);
    publicationSchemas = List.of(publication.withWorkflowOutcomes(recommended, failure).withUsage(),
        first.withUsage(), first, publication.withWorkflowOutcomes(questions, failure));
    implementationV9 = ReplySchema.read("implementation-v9")
        .withWorkflowOutcomes(questions, failure);
    previousImplementations = List.of(
        new ResponseContract(ReplyKind.IMPLEMENTATION, "sequential-v3",
            ReplySchema.read("sequential-v3").withWorkflowOutcomes(recommended, failure)
                .withUsage().json()),
        new ResponseContract(ReplyKind.IMPLEMENTATION, "implementation-v15",
            implementationV15.json()),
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
    mergeV1 = new ResponseContract(ReplyKind.MERGE, "merge-v1",
        ReplySchema.read("merge-v1").withWorkflowOutcomes(questions, failure).json());
    for (final ReplyKind kind : ReplyKind.values()) {
      final ReplySchema bundled = kind == ReplyKind.TICKET_DRAFTS
          ? ReplySchema.read("ticket-drafts") : ReplySchema.read(version(kind));
      if (bundled.json().has("oneOf") && kind != ReplyKind.CANCEL) {
        textOnly.put(kind, bundled.withWorkflowOutcomes(questions, failure));
      }
      final ReplySchema schema = switch (kind) {
        case CANCEL -> bundled.withWorkflowOutcomes(failure);
        case INVESTIGATION_INTERVIEW -> bundled.withQuestionItems(items);
        default -> bundled.withWorkflowOutcomes(current, failure);
      };
      final boolean usage = kind == ReplyKind.DESIGN || kind == ReplyKind.IMPLEMENTATION
          || kind == ReplyKind.TEST_FEATURE;
      if (usage) {
        beforeUsage.put(kind, contract(kind, bundled.withWorkflowOutcomes(typed, failure).json()));
      }
      if (textOnly.containsKey(kind)) {
        final ReplySchema prior = bundled.withWorkflowOutcomes(recommended, failure);
        originalRecommendations.put(kind,
            contract(kind, (usage ? prior.withUsage() : prior).json()));
        final ReplySchema previous = bundled.withWorkflowOutcomes(typed, failure);
        beforeRecommendations.put(kind, usage ? previous.withUsage() : previous);
      } else if (kind == ReplyKind.INVESTIGATION_INTERVIEW) {
        originalRecommendations.put(kind,
            contract(kind, bundled.withQuestionItems(original).json()));
      }
      schemas.put(kind, usage ? schema.withUsage() : schema);
      if (kind != ReplyKind.REWRITE && kind != ReplyKind.CATEGORY
          && kind != ReplyKind.CLASSIFICATION) {
        fixed.put(kind, contract(kind, schemas.get(kind).json()));
      }
    }
  }

  public ResponseContract sequential() {
    return sequential;
  }

  public ResponseContract priorPublication(Map<UUID, String> goals) {
    return GoalContract.build(ReplyKind.IMPLEMENTATION,
        implementationV12.json().deepCopy(), goals);
  }

  public ResponseContract forGoals(ReplyKind kind, Map<UUID, String> goals) {
    final ObjectNode schema = schemas.get(kind).json().deepCopy();
    return GoalContract.build(kind, schema, goals);
  }

  public ResponseContract categoryDiscussion(boolean knowledge) {
    return discussion(false, true, knowledge);
  }

  public ResponseContract discussion(boolean exports, boolean category, boolean knowledge) {
    if (exports && !category) {
      return fixed.get(ReplyKind.INVESTIGATION_CHAT);
    }
    final ObjectNode schema = schemas.get(ReplyKind.INVESTIGATION_CHAT).json().deepCopy();
    if (!exports) {
      schema.withObject("/properties").remove("files");
    }
    if (!category) {
      return new ResponseContract(ReplyKind.INVESTIGATION_CHAT, "investigation-chat-basic-v1",
          schema);
    }
    final ObjectNode change = categoryChange.json().deepCopy();
    if (!knowledge) {
      change.withObject("/properties/action").putArray("enum").add("EDIT");
    }
    schema.withObject("/properties").set("categoryChange", change);
    return new ResponseContract(ReplyKind.INVESTIGATION_CHAT,
        exports ? "category-discussion-v4" : "category-discussion-basic-v1", schema);
  }

  public ResponseContract sequentialPlan() {
    final ObjectNode schema = fixed.get(ReplyKind.BACKLOG_PLAN).definition();
    final ObjectNode plan = schema.withObject("/properties/plan/properties");
    plan.putObject("estimate").put("const", 1);
    final ObjectNode scope = plan.withObject("/scope/properties");
    scope.putObject("maximum").put("const", 1);
    scope.putObject("create").putArray("const").add("SEQUENTIAL");
    return new ResponseContract(ReplyKind.BACKLOG_PLAN, "backlog-plan-sequential-v1", schema);
  }

  public ResponseContract sequentialBatch() {
    final ObjectNode schema = fixed.get(ReplyKind.CREATION_BATCH).definition();
    final ObjectNode batch = schema.withObject("/properties/batch/properties");
    batch.putObject("complete").put("const", true);
    requireSequentialTicket(batch.withObject("/tickets"));
    return new ResponseContract(ReplyKind.CREATION_BATCH, "creation-batch-sequential-v1", schema);
  }

  public ResponseContract sequentialDraft(List<PromptEngineChoice> engines) {
    final ObjectNode schema = TicketDraftSchema.input(engines);
    final ObjectNode tickets = schema.withObject("/properties/tickets");
    tickets.withObject("/items").withArray("required").add("work");
    requireSequentialTicket(tickets);
    return new ResponseContract(ReplyKind.TICKET_DRAFTS, "ticket-drafts-sequential-v1", schema);
  }

  private static void requireSequentialTicket(ObjectNode tickets) {
    tickets.put("maxItems", 1);
    final ObjectNode fields = tickets.withObject("/items/properties");
    fields.withObject("/dependsOn").put("maxItems", 0);
    final ObjectNode work = fields.withObject("/work/properties");
    work.putObject("type").put("const", "SEQUENTIAL");
    work.putObject("scope").put("const", "");
    work.putObject("resource").put("const", "");
  }

  public ResponseContract execution(boolean creating, boolean editing, int maximum) {
    if (!editing) {
      return forRequest(ReplyKind.CREATION_BATCH, List.of(), List.of());
    }
    final ObjectNode schema = schemas.get(ReplyKind.BACKLOG_EDITS).json().deepCopy();
    schema.withObject("/properties/edits").put("maxItems", maximum);
    if (creating) {
      final ObjectNode batch = schemas.get(ReplyKind.CREATION_BATCH).json();
      schema.withObject("/$defs").setAll(batch.withObject("/$defs"));
      schema.withObject("/properties").set("batch", batch.at("/properties/batch"));
      schema.withObject("/properties/edits").remove("minItems");
      schema.withObject("/if/properties/edits").put("maxItems", 0);
      schema.withObject("/then").putArray("required").add("batch");
      return new ResponseContract(ReplyKind.BACKLOG_EDITS, "mixed-backlog-v1", schema);
    }
    return contract(ReplyKind.BACKLOG_EDITS, schema);
  }

  public ResponseContract withProposals(ResponseContract chat,
      List<PromptEngineChoice> engines, boolean knowledge) {
    final ObjectNode drafts = TicketDraftSchema.input(engines);
    final ObjectNode schema = chat.definition();
    if (knowledge) {
      schema.withObject("/properties").set("saveRequest", knowledgeRequest.json());
    }
    schema.set("$defs", drafts.required("$defs"));
    schema.withObject("/properties").set("tickets", drafts.at("/properties/tickets"));
    final ObjectNode plan = schemas.get(ReplyKind.BACKLOG_PLAN).json();
    schema.withObject("/$defs").setAll(plan.withObject("/$defs"));
    schema.withObject("/properties").set("plan", plan.at("/properties/plan"));
    schema.putObject("not").putArray("required").add("tickets").add("plan");
    if (knowledge) {
      for (final String field : List.of("proposedProductKnowledge", "lessons")) {
        final ObjectNode exclusive = schema.withArray("allOf").addObject();
        exclusive.putObject("if").putArray("required").add("saveRequest");
        exclusive.putObject("then").putObject("properties").putObject(field).put("maxItems", 0);
      }
      final ObjectNode changes = schemas.get(ReplyKind.IMPLEMENTATION).json();
      final ObjectNode definitions = changes.withObject("/$defs").deepCopy();
      definitions.remove("report");
      schema.withObject("/$defs").setAll(definitions);
      for (final String field : List.of("proposedProductKnowledge", "lessons")) {
        schema.withObject("/properties").set(field, changes.at("/oneOf/0/properties/" + field));
      }
    }
    final String version = schema.at("/properties").has("categoryChange")
        ? "category-discussion-v8" : "investigation-chat-v8";
    return new ResponseContract(ReplyKind.INVESTIGATION_CHAT, version, schema);
  }

  public ResponseContract discovery() {
    return discovery;
  }

  public ResponseContract forFact(int maximum) {
    return limited(ReplyKind.FACT, "fact", maximum);
  }

  public ResponseContract forSplit(int maximum) {
    final ObjectNode schema = schemas.get(ReplyKind.FACT_SPLIT).json().deepCopy();
    schema.withObject("/properties/facts/items").put("maxLength", maximum);
    return contract(ReplyKind.FACT_SPLIT, schema);
  }

  public ResponseContract withSplit(ResponseContract chat, int maximum, List<UUID> targets) {
    final ObjectNode schema = chat.definition();
    final ObjectNode split = forSplit(maximum).definition();
    split.remove("$schema");
    split.withObject("/properties/facts").remove("anyOf");
    split.withObject("/properties/facts").put("minItems", 2);
    split.withArray("required").add("proposal");
    final ArrayNode choices = split.withObject("/properties/proposal").putArray("enum");
    targets.forEach(id -> choices.add(id.toString()));
    schema.withObject("/properties").set("split", split);
    for (final String field : List.of("saveRequest", "proposedProductKnowledge", "lessons")) {
      schema.withArray("allOf").addObject().putObject("not").putArray("required")
          .add("split").add(field);
    }
    return new ResponseContract(ReplyKind.INVESTIGATION_CHAT, "proposal-discussion-v1", schema);
  }

  public ResponseContract forSummary(int maximum) {
    return limited(ReplyKind.SUMMARY, "summary", maximum);
  }

  private ResponseContract limited(ReplyKind kind, String field, int maximum) {
    final ObjectNode schema = schemas.get(kind).json().deepCopy();
    schema.withObject("/properties/" + field).put("maxLength", maximum);
    return contract(kind, schema);
  }

  public ResponseContract forRequest(ReplyKind kind, List<PromptEngineChoice> engines,
      List<String> categories) {
    return forRequest(kind, engines, categories, false);
  }

  public ResponseContract forRequest(ReplyKind kind, List<PromptEngineChoice> engines,
      List<String> categories, boolean yolo) {
    if (kind == ReplyKind.TICKET_DRAFTS) {
      return contract(kind, TicketDraftSchema.input(engines));
    }
    if (fixed.containsKey(kind)) {
      return fixed.get(kind);
    }
    final ObjectNode schema = schemas.get(kind).json().deepCopy();
    if (kind == ReplyKind.REWRITE) {
      if (engines.isEmpty()) {
        throw new IllegalArgumentException("Ticket rewrite requires an available engine choice.");
      }
      schema.withObject("/$defs/engine").set("enum", ResponseContract.JSON.valueToTree(engines));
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
    if (kind == ReplyKind.IMPLEMENTATION) {
      final Optional<ResponseContract> historical = HistoricalImplementation.restore(prompt);
      if (historical.isPresent()) {
        return historical.get();
      }
    }
    if (kind == ReplyKind.IMPLEMENTATION && matches(prompt, sequential)) {
      return sequential;
    }
    if (kind == ReplyKind.IMPLEMENTATION && matches(prompt, sequentialV2)) {
      return sequentialV2;
    }
    if (kind == ReplyKind.IMPLEMENTATION
        && matches(prompt, "implementation-v12", implementationV12.json().toString())) {
      return new ResponseContract(kind, "implementation-v12", implementationV12.json());
    }
    if (kind == ReplyKind.IMPLEMENTATION && matches(prompt, sequentialV1)) {
      return sequentialV1;
    }
    if (kind == ReplyKind.DREAMING) {
      for (final ResponseContract saved : previousDreams) {
        if (matches(prompt, saved)) {
          return saved;
        }
      }
      return matches(prompt, discovery) ? discovery : fixed.get(kind);
    }
    final ResponseContract original = originalRecommendations.get(kind);
    if (original != null && matches(prompt, original)) {
      return original;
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
    if (kind == ReplyKind.IMPLEMENTATION) {
      for (final ReplySchema schema : publicationSchemas) {
        if (matches(prompt, "implementation-v10", schema.json().toString())) {
          return new ResponseContract(kind, "implementation-v10", schema.json());
        }
      }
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
      final ResponseContract recommended = GoalContract.build(kind, original.definition(), goals);
      if (matches(prompt, recommended)) {
        return recommended;
      }
      if (kind == ReplyKind.IMPLEMENTATION && !legacy) {
        final ResponseContract direct = GoalContract.build(kind,
            implementationV15.json().deepCopy(), goals);
        if (matches(prompt, direct)) {
          return direct;
        }
        final ResponseContract reviewed = GoalContract.review(implementationV12.json().deepCopy(),
            goals);
        if (matches(prompt, reviewed)) {
          return reviewed;
        }
        final ResponseContract published = priorPublication(goals);
        if (matches(prompt, published)) {
          return published;
        }
        for (final ReplySchema schema : publicationSchemas) {
          final ResponseContract historical = GoalContract.build(kind, schema.json().deepCopy(),
              goals);
          if (matches(prompt, historical)) {
            return historical;
          }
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
    if (kind == ReplyKind.MERGE && matches(prompt, mergeV1)) {
      return mergeV1;
    }
    return forRequest(kind, List.of(), List.of());
  }

  private static ResponseContract dreamContract(String version) throws IOException {
    return new ResponseContract(ReplyKind.DREAMING, version, ReplySchema.read(version).json());
  }

  private static ResponseContract previousImplementation(String version, ReplySchema questions,
      ReplySchema failure) throws IOException {
    return new ResponseContract(ReplyKind.IMPLEMENTATION, version,
        ReplySchema.read(version).withWorkflowOutcomes(questions, failure).json());
  }

  private static boolean matches(String prompt, ResponseContract contract) {
    return matches(prompt, contract.version(), contract.schema())
        || matches(prompt, contract.version(), contract.compactSchema());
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
      case REWRITE, MERGE -> "-v2";
      case INVESTIGATION_CHAT -> "-v6";
      case DREAMING -> "-v5";
      case IMPLEMENTATION -> "-v17";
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

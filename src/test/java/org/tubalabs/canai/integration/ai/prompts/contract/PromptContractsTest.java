package org.tubalabs.canai.integration.ai.prompts.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.report.Excitement;

class PromptContractsTest {
  private static final PromptEngineChoice ENGINE = new PromptEngineChoice("fixture", null, null);
  private static final String ENGINE_JSON = """
      {"harness":"fixture","model":null,"effort":null}""";
  private static final String QUESTIONS = """
      {"outcome":"needs_input","questions":["Which layout?", "Which devices?"],"progress":"Plan A"}
      """;
  private final PromptContracts contracts = new PromptContracts();

  PromptContractsTest() throws IOException {
  }

  @Test
  void recoversOnlyTheExactHistoricalContractAndRetainsTheReason() throws IOException {
    final String original = SavedImplementation.publishedRequest();
    final String reply = """
        {"outcome":"escalate","reason":"Keep the work already in the checkout."}
        """;
    final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, original);
    assertThat(saved.validate(reply)).isInstanceOfSatisfying(PromptReply.Failure.class,
        failure -> assertThat(failure.reason())
            .isEqualTo("Keep the work already in the checkout."));
    final String changed = original.replace("browserVerification", "verification");
    assertThat(HistoricalImplementation.restore(changed)).isEmpty();
    assertThat(HistoricalImplementation.restore("## Final reply (implementation-v16)\n"
        + original)).isEmpty();
  }

  @Test
  void sequentialVerificationUsesFilesWithoutAnIntermediateToolCall() throws IOException {
    final String text = """
        {"outcome":"continue","sequence":0,"item":1,"action":"fail","evidence":"Checked"}""";
    final String reply = text.substring(0, text.length() - 1) + """
        ,"screenshots":[{"file":"media-1.png","alt":"Label"}]}""";
    final ResponseContract contract = contracts.sequential();
    assertThat(contract.validate(reply)).isInstanceOf(PromptReply.Sequential.class);
    assertThat(contract.validate(text)).isInstanceOf(PromptReply.Sequential.class);
    rejects(contract, reply.replace("Checked", " "), reply.replace("media-", "../media-"),
        reply.replace("file", "base64"), reply.replace("alt", "data"),
        reply.replace("Label", " "));
    final ReplySchema old = SavedImplementation.priorWorkflow("sequential-v1").withUsage();
    final ResponseContract restored = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
        "## Final reply (sequential-v1)\n" + old.json());
    assertThat(restored.validate(text.replace("}", ",\"checkpoints\":[]}")))
        .isInstanceOf(PromptReply.Sequential.class);
    rejects(restored, reply);
  }

  @ParameterizedTest
  @EnumSource(ReplyKind.class)
  void previewsMatchTheSchemaAndEveryExampleParsesAsAnAnswer(ReplyKind kind) throws IOException {
    final ResponseContract contract = contracts.forRequest(kind,
        List.of(new PromptEngineChoice("codex", null, null)), List.of("Interface"), true);
    final String description = contract.description();
    assertThat(description).contains("JSON only.").doesNotContain("$schema", "additionalProperties");
    if (kind == ReplyKind.DREAMING) {
      assertThat(description).contains("generality:{id -> integer minimum=1 maximum=5}");
    } else if (kind == ReplyKind.CODE_HEALTH) {
      assertThat(description).contains("coverage:{string ->", "INSUFFICIENT");
    }
    final PromptContracts.Preview preview = contracts.preview(kind);
    final ObjectNode schema = ResponseContract.JSON.readValue(contract.schema(), ObjectNode.class);
    if (kind == ReplyKind.REWRITE || kind == ReplyKind.TICKET_DRAFTS) {
      assertThat(schema.withObject("/$defs/engine").remove("enum")).isNotNull();
    } else if (kind == ReplyKind.CLASSIFICATION) {
      assertThat(schema.withObject("/properties/categories/items").remove("enum")).isNotNull();
    } else if (kind == ReplyKind.CATEGORY) {
      assertThat(schema.withObject("/properties/existingCategory").remove("enum")).isNotNull();
    }
    assertThat(schema.findValues("examples")).isEmpty();
    assertThat(ResponseContract.JSON.readTree(preview.schema())).isEqualTo(schema);
    assertThat(preview.version()).isEqualTo(contract.version());
    assertThat(preview.examples()).isNotEmpty()
        .allSatisfy(example -> assertThat(contract.validate(example)).isNotNull());
  }

  @Test
  void requiresOneGeneralityRatingPerCheckedEntryAndRestoresPreviousReviews() throws IOException {
    final UUID id = UUID.randomUUID();
    final String old = """
        {"examined":"Testing","checked":["%s"],"tickets":[],"findings":[]}
        """.formatted(id).strip();
    final String prompt = "## Final reply (dreaming-v1)\n" + ReplySchema.read("dreaming-v1").json();
    assertThat(contracts.forSavedWorkflow(ReplyKind.DREAMING, prompt).validate(old))
        .isInstanceOf(PromptReply.Dream.class);
    final String current = old.substring(0, old.length() - 1)
        + ",\"generality\":{\"" + id + "\":5}}";
    final ResponseContract dream = contract(ReplyKind.DREAMING);
    assertThat(dream.validate(current)).isInstanceOfSatisfying(PromptReply.Dream.class,
        reply -> assertThat(reply.generality()).containsEntry(id, 5));
    rejects(dream, old, current.replace(":5", ":6"), current.replace(":5", ":0"),
        current.replace("{\"" + id + "\":5}", "{}"));
  }

  @Test
  void restoresBothEarlierDreamingSchemas() throws IOException {
    for (final String version : List.of("deep-dream-v1", "deep-dream-v2", "dreaming-v2",
        "dreaming-v3")) {
      final ReplySchema schema = ReplySchema.read(version);
      final String prompt = "## Final reply (" + version + ")\n" + schema.json();
      final ResponseContract restored = contracts.forSavedWorkflow(ReplyKind.DREAMING, prompt);
      assertThat(restored.version()).isEqualTo(version);
      assertThat(restored.validate(schema.examples().getFirst()))
          .isInstanceOf(PromptReply.Dream.class);
    }
  }

  @Test
  void discoveryFiltersFindingsIndividuallyAndPreservesSavedReplies() throws IOException {
    final String response = """
        {"examined":"Filters","checked":[],"tickets":[],"files":["guide"],"findings":[%s]}
        """;
    final String old = """
        {"action":"CREATE","kind":"PRODUCT","summary":"Filters","category":"UI",
         "content":"Preserve filters.","citation":"guide","evidence":"Line 5","reason":"Monitor"}
        """;
    final String lesson = old.replace("PRODUCT", "LESSON");
    final String supported = lesson.replace("\"reason\"", """
        "repositoryRelevance":"Our board refreshes during edits.","reason"
        """);
    final String prompt = "## Final reply (deep-dream-v2)\n"
        + ReplySchema.read("deep-dream-v2").json();
    final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.DREAMING, prompt);
    final String previous = response.formatted(old + "," + lesson);
    assertThat(((PromptReply.Dream) saved.validate(previous)).findings()).hasSize(2);
    final ResponseContract current = contracts.discovery();
    assertThat(((PromptReply.Dream) current.validate(previous)).findings()).isEmpty();
    final String mixed = response.formatted(String.join(",", old, lesson, supported,
        supported.replace("Line 5", " "),
        supported.replace("Our board refreshes during edits.", "")));
    assertThat(((PromptReply.Dream) current.validate(mixed)).findings()).hasSize(1);
  }

  @Test
  void restoresTheTypedGoalContractFromBeforeUsageReports() throws IOException {
    final ReplySchema questions = ReplySchema.read("questions-v1")
        .withQuestionItems(ReplySchema.read("question-v2"));
    final ReplySchema previous = ReplySchema.read("implementation-v10")
        .withWorkflowOutcomes(questions, ReplySchema.read("failure-v1"));
    final ResponseContract old = GoalContract.build(ReplyKind.IMPLEMENTATION, previous.json(),
        Map.of(UUID.randomUUID(), "Save"));
    final String prompt = "## Final reply (" + old.version() + ")\n" + old.schema();
    assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt).schema())
        .isEqualTo(old.schema());
  }

  @Test
  void ordinaryRepliesCannotCarrySuggestionsOrApprovals() throws IOException {
    final ResponseContract discussion = contract(ReplyKind.INVESTIGATION);
    discussion.validate("{\"answer\":\"Review the proposed change.\"}");
    rejects(discussion, "{\"answer\":\"OK\",\"saveRequest\":{\"kind\":\"PRODUCT\"}}",
        "{\"answer\":\"OK\",\"approve\":true}",
        ReplySchema.read("ticket-drafts").examples().getFirst());
  }

  @Test
  void rejectsInlineFilesAndUnsafeDownloadNames() {
    final ResponseContract chat = contract(ReplyKind.INVESTIGATION_CHAT);
    final String answer = """
        {"answer":"Attached","files":[{"name":"notes.txt","text":"hi"},
        {"name":"image.bin","base64":"AP8="}]}
        """;
    rejects(chat, answer);
    rejects(contracts.categoryDiscussion(false), answer);
    rejects(contracts.discussion(true, true, true), answer);
    rejects(contract(ReplyKind.INVESTIGATION), answer);
    final String files = """
        {"answer":"Attached","files":[{"name":"notes.txt","fileId":"%s"},
        {"name":"image.bin","fileId":"%s"}]}
        """.formatted(UUID.randomUUID(), UUID.randomUUID());
    chat.validate(files);
    rejects(chat, files.replace("notes.txt", "../notes.txt"),
        files.replace("notes.txt", "NUL.txt"), files.replace("notes.txt", "IMAGE.bin"),
        files.replace("\"fileId\"", "\"path\""),
        files.replace("\"fileId\"", "\"base64\":\"AA==\",\"fileId\""));
  }

  @Test
  void requiresOneSourceAndLimitsGeneratedReferencesToEnabledChats() {
    final String id = UUID.randomUUID().toString();
    final String answer = """
        {"answer":"Attached","files":[{"name":"sample.bin","fileId":"%s"}]}
        """.formatted(id);
    for (final boolean category : List.of(false, true)) {
      final ResponseContract enabled = contracts.discussion(true, category, true);
      enabled.validate(answer);
      rejects(enabled, answer.replace(id, "../sample.bin"), answer.replace(id, "1-1-1-1-1"),
          answer.replace("\"fileId\"", "\"text\":\"data\",\"fileId\""),
          answer.replace("\"fileId\"", "\"path\""));
      rejects(contracts.discussion(false, category, true), answer);
    }
  }

  @Test
  void isolatesCategoryRecommendationsAndRejectsConflictingActions() {
    final ResponseContract discussion = contracts.categoryDiscussion(true);
    final String delete = """
        {"answer":"Retire this.","categoryChange":{"action":"DELETE","reason":"Obsolete"}}
        """;
    final String edit = """
        {"answer":"Check focus.","categoryChange":{"action":"EDIT","color":"#00A2ef",
        "reason":"Distinct from navigation."}}
        """;
    discussion.validate(delete);
    discussion.validate(edit);
    contracts.categoryDiscussion(false).validate(edit);
    rejects(contracts.categoryDiscussion(false), delete);
    rejects(contract(ReplyKind.INVESTIGATION), delete, edit);
    rejects(discussion, edit.replace("EDIT", "DELETE"), edit.replace("EDIT", "MERGE"),
        edit.replace("#00A2ef", "red"), delete.replace("DELETE", "EDIT"));
  }

  @Test
  void instructionRepliesContainOnlyANonemptyMarkdownBody() {
    final ResponseContract draft = contract(ReplyKind.INSTRUCTION_DRAFT);
    assertThat(draft.validate("{\"markdown\":\"# Review\\n\\n- Verify focus.\"}"))
        .isEqualTo(new PromptReply.Instructions("# Review\n\n- Verify focus."));
    rejects(draft, "{\"markdown\":\"  \\n\"}", "{\"markdown\":\"Bad\\u0000\"}",
        "{\"markdown\":\"Text\",\"save\":true}", "{\"markdown\":\"A\",\"markdown\":\"B\"}",
        "{\"markdown\":22}", "{\"markdown\":\"A\"} {}", QUESTIONS);
  }

  @Test
  void interviewAllowsReadinessOrUpToFourDistinctQuestionsOnly() {
    final ResponseContract interview = contract(ReplyKind.INVESTIGATION_INTERVIEW);
    final String round = """
        {"answer":"A summary","questions":["A?", "B?", "C?", "D?"]}
        """;
    final PromptReply.Interview reply = (PromptReply.Interview) interview.validate(round);
    assertThat(reply.markdown()).containsSubsequence("A summary", "1. A?", "4. D?");
    assertThat(interview.validate("{\"answer\":\"Ready\",\"questions\":[]}"))
        .isEqualTo(new PromptReply.Interview("Ready", List.of()));
    rejects(interview, round.replace("\"D?\"", "\"D?\",\"E?\""), round.replace("D?", " "),
        round.replace("D?", "A?"), QUESTIONS, "{\"answer\":\"No assessment\"}",
        "{\"tickets\":[]}");
    rejects(contract(ReplyKind.INVESTIGATION), round);
  }

  @Test
  void featureReportsRequireObservationsAndRejectPublication() throws IOException {
    final ResponseContract feature = contract(ReplyKind.TEST_FEATURE);
    final String report = ReplySchema.read("test-feature-v1").examples().getFirst();
    assertThat(feature.validate(report)).isInstanceOf(PromptReply.FeatureReport.class);
    assertThat(feature.permitsPublication(List.of())).isFalse();
    rejects(feature, report.replace("observed", "reason"),
        report.replace("tested", "implemented"),
        report.replace("\"tested\"", "\"tested\",\"testingCommit\":\"abc\""));
  }

  @Test
  void limitsProposedWorkToDraftableTypesAndValidMaintenanceAccess() throws IOException {
    final String single = ReplySchema.read("ticket-drafts").examples().getFirst();
    final String sequential = single.replace("IMPLEMENTATION", "SEQUENTIAL")
        .replace("Restore the selected category when I reopen the board.",
            "Check each board.\\n## Ordered subtasks\\nWest\\nEast");
    assertThat(draft(sequential).tickets().getFirst().work().type())
        .isEqualTo(TicketType.SEQUENTIAL);
    for (final String field : List.of("scope", "resource")) {
      final ObjectNode invalid = (ObjectNode) ResponseContract.JSON.readTree(sequential);
      ((ObjectNode) invalid.at("/tickets/0/work")).put(field, "READ_ONLY");
      assertThatThrownBy(() -> draft(invalid.toString())).hasMessage("Invalid draft input");
    }
    draft(single.replace("IMPLEMENTATION", "YOLO"));
    assertThatThrownBy(() -> draft(single.replace("IMPLEMENTATION", "MICRO_IMPLEMENTATION")))
        .isInstanceOf(IllegalArgumentException.class);
    draft(single.replace("IMPLEMENTATION", "TEST_FEATURE"));
    assertThatThrownBy(() -> draft(single.replace("IMPLEMENTATION", "DREAMING")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> draft(single.replace("IMPLEMENTATION", "MAINTENANCE")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void blenderCanBeProposedIndividuallyOrInABatchWithoutCustomArguments() throws IOException {
    final Maintenance blender = new Maintenance(Maintenance.Scope.BLENDER, "");
    final ObjectNode single = (ObjectNode) ResponseContract.JSON.readTree(
        ReplySchema.read("ticket-drafts").examples().getFirst());
    final ObjectNode work = (ObjectNode) single.at("/tickets/0/work");
    work.put("type", "MAINTENANCE").put("scope", "BLENDER");
    assertThat(draft(single.toString()).tickets().getFirst().work().maintenance())
        .contains(blender);
    final ObjectNode batch = (ObjectNode) ResponseContract.JSON.readTree(
        ReplySchema.read("creation-batch-v1").examples().getFirst());
    ((ObjectNode) batch.at("/batch/tickets/0")).set("work", work);
    final ResponseContract creation = contract(ReplyKind.CREATION_BATCH);
    assertThat(creation.validate(batch.toString())).isInstanceOfSatisfying(PromptReply.Batch.class,
        reply -> assertThat(reply.batch().orElseThrow().tickets().getFirst().work().maintenance())
            .contains(blender));
    work.put("resource", "other.zip");
    rejects(creation, batch.toString());
    assertThatThrownBy(() -> draft(single.toString())).isInstanceOf(IllegalArgumentException.class);
  }

  private PromptReply.Proposals draft(String json) throws IOException {
    final ObjectNode input = TicketDraftSchema.input(
        List.of(new PromptEngineChoice("codex", null, null)));
    final Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
        .getSchema(input);
    if (!schema.validate(ResponseContract.JSON.readTree(json)).isEmpty()) {
      throw new IllegalArgumentException("Invalid draft input");
    }
    return TicketDraftSchema.parse(ResponseContract.JSON.readValue(json, new TypeReference<>() {}));
  }

  @Test
  void editsMustBeExplicitAndMatchTheApprovedOperation() throws IOException {
    final ResponseContract mixed = contracts.execution(true, true, 2);
    final ResponseContract editing = contracts.execution(false, true, 1);
    final String change = ReplySchema.read("backlog-edits-v1").examples().getFirst();
    final String batch = ReplySchema.read("creation-batch-v1").examples().getFirst();
    final String empty = "{\"edits\":[]}";
    final String done = "{\"answer\":\"Done\"}";
    rejects(editing, done, empty, batch, change.replace("HIGH", "UNKNOWN"));
    rejects(mixed, done, empty, batch);
    rejects(contracts.execution(true, false, 2), change);
    assertThat(mixed.validate(change)).isInstanceOf(PromptReply.Batch.class);
    assertThat(editing.validate(change)).isInstanceOf(PromptReply.Batch.class);
    assertThat(mixed.validate("{\"edits\":[]," + batch.substring(1)))
        .isInstanceOf(PromptReply.Batch.class);
  }

  @Test
  void batchesRequireDraftsCoverageAndCompletion() throws IOException {
    final ResponseContract contract = contract(ReplyKind.CREATION_BATCH);
    final String example = ReplySchema.read("creation-batch-v1").examples().getFirst();
    final ObjectNode reply = (ObjectNode) ResponseContract.JSON.readTree(example);
    rejects(contract, "{\"answer\":\"Done\"}");
    for (final String field : List.of("tickets", "remaining", "complete")) {
      final ObjectNode missing = reply.deepCopy();
      missing.withObject("/batch").remove(field);
      rejects(contract, missing.toString());
    }
    reply.withObject("/batch").put("complete", false);
    rejects(contract, reply.toString());
  }

  @Test
  void automaticPlansRequireScopeAssignmentsAndANumericEstimate() throws IOException {
    final ResponseContract contract = contract(ReplyKind.BACKLOG_PLAN);
    final String example = ReplySchema.read("backlog-plan-v1").examples().getFirst();
    final ObjectNode reply = (ObjectNode) ResponseContract.JSON.readTree(example);
    rejects(contract, "{\"answer\":\"Done\"}");
    for (final String field : List.of("estimate", "scope", "assignments")) {
      final ObjectNode missing = reply.deepCopy();
      missing.withObject("/plan").remove(field);
      rejects(contract, missing.toString());
    }
    for (final String value : List.of("0", "-1", "1.5", "\"3\"")) {
      reply.withObject("/plan").set("estimate", ResponseContract.JSON.readTree(value));
      rejects(contract, reply.toString());
    }
  }

  @Test
  void readsHistoricalTopLevelAssignments() throws IOException {
    final String legacy = """
        {"answer":"Estimated tickets: 2"}
        """;
    assertThat(ResponseContract.JSON.readValue(legacy, PromptReply.CreationPlan.class)
        .assignments()).isEmpty();
    final String previous = """
        {"answer":"Estimated tickets: 1","assignments":[{"number":1,"title":"Storage",
        "dependsOnTicketIds":["CA-260101-ABC234"]}]}
        """;
    assertThat(ResponseContract.JSON.readValue(previous, PromptReply.CreationPlan.class)
        .assignments()).singleElement().satisfies(item -> assertThat(item.title())
            .isEqualTo("Storage"));
    rejects(contract(ReplyKind.INVESTIGATION), previous);
  }

  @Test
  void draftRepliesRequireTicketsAndConstrainEngines() throws IOException {
    final ResponseContract drafts = contracts.forRequest(ReplyKind.TICKET_DRAFTS,
        List.of(new PromptEngineChoice("codex", null, null)), List.of());
    final String valid = ReplySchema.read("ticket-drafts").examples().getFirst();
    rejects(drafts, "{\"answer\":\"Done\"}", "{\"tickets\":[]}", valid.replace("codex", "other"));
    assertThat(drafts.validate(valid)).isInstanceOfSatisfying(PromptReply.Answer.class,
        answer -> assertThat(answer.tickets()).hasSize(1));
  }

  @Test
  void requiresExplicitDistinctEarlierNumbersForEveryProposal() throws IOException {
    final List<String> examples = ReplySchema.read("ticket-drafts").examples();
    assertThat(examples).hasSize(2);
    final PromptReply.Proposals single = draft(examples.get(0));
    assertThat(single.tickets()).singleElement()
        .satisfies(proposal -> assertThat(proposal.dependsOn()).isEmpty());
    final PromptReply.Proposals graph = draft(examples.get(1));
    assertThat(graph.tickets()).extracting(PromptReply.Proposal::dependsOn)
        .containsExactly(List.of(), List.of(1), List.of(1), List.of(2, 3));
    final ObjectNode json = (ObjectNode) ResponseContract.JSON.readTree(examples.get(1));
    final ObjectNode second = (ObjectNode) json.at("/tickets/1");
    assertThat(single.tickets().getFirst().dependsOnTicketIds()).extracting(id -> id.value())
        .containsExactly("CA-260101-ABC234");
    final String field = "dependsOnTicketIds";
    second.remove(field);
    assertThatThrownBy(() -> draft(json.toString())).isInstanceOf(IllegalArgumentException.class);
    final PromptReply.Proposals legacy = ResponseContract.JSON.treeToValue(json,
        PromptReply.Proposals.class);
    assertThat(legacy.tickets().get(1).dependsOnTicketIds()).isEmpty();
    second.putArray(field).add("ABC234");
    assertThatThrownBy(() -> draft(json.toString())).isInstanceOf(IllegalArgumentException.class);
    second.putArray(field).add("CA-260101-ABC234").add("CA-260101-ABC234");
    assertThatThrownBy(() -> draft(json.toString())).isInstanceOf(IllegalArgumentException.class);
    second.putArray(field);
    second.remove("dependsOn");
    assertThatThrownBy(() -> draft(json.toString())).isInstanceOf(IllegalArgumentException.class);
    for (final String invalid : List.of("[0]", "[2]", "[3]", "[1,1]", "null", "[1.5]",
        "[\"1\"]", "1")) {
      second.set("dependsOn", ResponseContract.JSON.readTree(invalid));
      assertThatThrownBy(() -> draft(json.toString())).isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void rewriteAcceptsNewCategoriesAndOnlyEngineTuplesInTheRequest() {
    final ResponseContract contract = contract(ReplyKind.REWRITE);
    final String reply = """
        {"title":"Layout","text":"Line one\\nLine two","designEngine":%s,
         "implementationEngine":%s,"categories":["Board","New category"]}"""
        .formatted(ENGINE_JSON, ENGINE_JSON);
    final PromptReply.Rewrite result = (PromptReply.Rewrite) contract.validate(reply);
    assertThat(result.text()).isEqualTo("Line one\nLine two");
    assertThat(result.designEngine()).isEqualTo(ENGINE);
    assertThat(result.categories()).containsExactly("Board", "New category");
    rejects(contract, reply.replace("fixture", "other"), reply.replace("null", "\"other\""),
        reply.replace("New category", "board"), reply.replace("New category", "a,b"),
        reply.replace("Layout", "Layout\\nmore"), reply.replace("designEngine", "extra"));
  }

  @Test
  void categoryValidationKeepsTheOriginalCatalogAndAcceptsAnExplicitNull() {
    final ResponseContract first = contract(ReplyKind.CATEGORY);
    final ResponseContract next = contracts.forRequest(ReplyKind.CATEGORY, List.of(), List.of());
    final String match = "{\"existingCategory\":\"Board\"}";
    assertThat(first.validate(match)).isEqualTo(new PromptReply.Category(Optional.of("Board")));
    assertThat(next.validate("{\"existingCategory\":null}"))
        .isEqualTo(new PromptReply.Category(Optional.empty()));
    rejects(next, match);
    rejects(first, "{}", "{\"existingCategory\":\"board\"}", match + " {}", match + " trailing",
        "{\"existingCategory\":null,\"existingCategory\":\"Board\"}", "null", "");
  }

  @ParameterizedTest
  @EnumSource(value = ReplyKind.class, names = {"DESIGN", "IMPLEMENTATION", "MERGE", "REVERT"})
  void workflowContractsAcceptOneRoundOrAnExplicitFailure(ReplyKind kind) {
    final ResponseContract contract = contract(kind);
    assertThat(contract.validate(QUESTIONS)).isEqualTo(new PromptReply.Questions("needs_input",
        List.of(new InputQuestion("Which layout?"), new InputQuestion("Which devices?")), "Plan A"));
    assertThat(contract.validate("""
        {"outcome":"failed","reason":"Checkout missing","progress":"Recovered plan"}"""))
        .isInstanceOf(PromptReply.Failure.class);
    rejects(contract, "{}", QUESTIONS.replace("\"Which layout?\", \"Which devices?\"", ""),
        QUESTIONS.replace("Which devices?", "Which layout?"));
  }

  @Test
  void sharesRecommendationsAndRestoresThePriorGoalContract() throws IOException {
    final ResponseContract current = contracts.forGoals(ReplyKind.IMPLEMENTATION, Map.of());
    final String items = """
        [{"question":"Format?","type":"CHOICE","options":["CSV","PDF"],"recommendation":"PDF"}]
        """;
    final String reply = """
        {"outcome":"needs_input","questions":%s,"progress":""}
        """.formatted(items);
    final PromptReply.Questions questions = (PromptReply.Questions) current.validate(reply);
    assertThat(questions.questions().getFirst().recommendation()).isEqualTo("PDF");
    final PromptReply.Interview assessment = (PromptReply.Interview)
        contract(ReplyKind.INVESTIGATION_INTERVIEW)
            .validate("{\"answer\":\"Checking\",\"questions\":" + items + "}");
    assertThat(assessment.questions()).isEqualTo(questions.questions());
    rejects(current, reply.replace(":\"PDF\"", ":\"Other\""));
    final ReplySchema old = ReplySchema.read("questions-v1")
        .withQuestionItems(ReplySchema.read("question-v2"));
    final ResponseContract before = GoalContract.build(ReplyKind.IMPLEMENTATION,
        ReplySchema.read("implementation-v10").withWorkflowOutcomes(old,
            ReplySchema.read("failure-v1")).withUsage().json(), Map.of());
    final String prompt = "## Final reply (" + before.version() + ")\n" + before.schema();
    final ResponseContract restored = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt);
    assertThat(restored.schema()).isEqualTo(before.schema());
    rejects(restored, reply);
  }

  @Test
  void typedQuestionsWorkInBothContractsAndKeepSavedGoalSchemasDistinct() throws IOException {
    final ResponseContract current = contracts.forGoals(ReplyKind.IMPLEMENTATION, Map.of());
    final String typed = """
        [{"question":"Where?","type":"CHOICE","options":["Home","Office"]},
         {"question":"Days?","type":"INTEGER","options":["2"]},
         {"question":"Color?","type":"RGB"}]
        """;
    final String reply = """
        {"outcome":"needs_input","questions":%s,"progress":""}
        """.formatted(typed);
    final PromptReply.Questions questions = (PromptReply.Questions) current.validate(reply);
    final ResponseContract interview = contract(ReplyKind.INVESTIGATION_INTERVIEW);
    final String assessment = "{\"answer\":\"Checking\",\"questions\":" + typed + "}";
    assertThat(((PromptReply.Interview) interview.validate(assessment)).questions())
        .isEqualTo(questions.questions());
    rejects(current, reply.replace("RGB", "Unknown"), reply.replace("2", "2.1"),
        reply.replace("Home", "Office"), reply.replace("\"Home\",", ""),
        reply.replace("CHOICE", "BOOLEAN"), reply.replace("RGB", "DATE\",\"answer\":\"x"));
    final ResponseContract previous = GoalContract.build(ReplyKind.IMPLEMENTATION,
        ReplySchema.read("implementation-v10").withWorkflowOutcomes(
            ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1")).json(), Map.of());
    final String prompt = "## Final reply (" + previous.version() + ")\n" + previous.schema();
    final ResponseContract restored = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt);
    rejects(restored, reply);
    assertThat(restored.validate(QUESTIONS)).isEqualTo(current.validate(QUESTIONS));
  }

  @Test
  void onlyMergeCanReportABuildConflict() throws IOException {
    final String reply = """
        {"outcome":"build_conflict","reason":"Duplicate field.","progress":"Checked build."}
        """;
    assertThat(contract(ReplyKind.MERGE).validate(reply)).isEqualTo(
        new PromptReply.Failure("build_conflict", "Duplicate field.", "Checked build."));
    rejects(contract(ReplyKind.MERGE), reply.replace("Duplicate field.", ""));
    rejects(contract(ReplyKind.IMPLEMENTATION), reply);
    rejects(contract(ReplyKind.REVERT), reply);
    final String original = ReplySchema.read("merge-v1")
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"))
        .json().toString();
    final String saved = "Merge task\n\n## Final reply (merge-v1)\n" + original + "\n\nTicket";
    final ResponseContract legacy = contracts.forSavedWorkflow(ReplyKind.MERGE, saved);
    assertThat(legacy.version()).isEqualTo("merge-v1");
    rejects(legacy, reply);
    final String current = "## Final reply (merge-v2)\n" + contract(ReplyKind.MERGE).schema();
    assertThat(contracts.forSavedWorkflow(ReplyKind.MERGE, current + saved).version())
        .isEqualTo("merge-v2");
  }

  @Test
  void publicationContractsExplainTheCommitsAndRecoverEarlierCompactReplies() {
    final Map<UUID, String> goals = Map.of(UUID.randomUUID(), "Open settings");
    for (final ResponseContract contract : List.of(contract(ReplyKind.IMPLEMENTATION),
        contracts.forGoals(ReplyKind.IMPLEMENTATION, goals))) {
      final String description = contract.description();
      assertThat(description).endsWith("Full commit IDs: source = merged ticket tip, "
          + "target = pre-merge testing tip (first parent), testingCommit = published merge.");
      final String previous = description.substring(0, description.lastIndexOf('\n'));
      final String header = "## Final reply (" + contract.version() + ")\n";
      assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, header + previous).schema())
          .isEqualTo(contract.schema());
    }
    assertThat(contracts.sequential().description()).doesNotContain("Full commit IDs");
  }

  @Test
  void compactChoicesRecoverIdenticalMultilineDescriptionsIndependently() throws IOException {
    final String text = "Repeat \"this\".\n## Final reply (implementation-v10)";
    final Map<UUID, String> goals = Map.of(UUID.randomUUID(), text, UUID.randomUUID(), text);
    final ResponseContract contract = contracts.forGoals(ReplyKind.IMPLEMENTATION, goals);
    final String prompt = "## Final reply (" + contract.version() + ")\n" + contract.description();
    assertThat(GoalContract.goals(prompt, ReplyKind.IMPLEMENTATION)).isEqualTo(goals);
    assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt).schema())
        .isEqualTo(contract.schema());
    goals.keySet().forEach(id -> assertThat(prompt).containsOnlyOnce(id.toString()));
  }

  @Test
  void goalRepliesBindEveryIdAndTheOriginalTestedText() throws IOException {
    final UUID first = UUID.randomUUID();
    final UUID second = UUID.randomUUID();
    final Map<UUID, String> goals = Map.of(first, "Open settings", second, "Inspect filter");
    final ResponseContract contract = contracts.forGoals(ReplyKind.IMPLEMENTATION, goals);
    final String prompt = "## Final reply (" + contract.version() + ")\n" + contract.schema();
    final String reviewed = """
        {"outcome":"implemented","source":"cccccccccccccccccccccccccccccccccccccccc",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "summary":"Verified layout",
         "report":{"excitement":"AVERAGE",
           "paragraphs":["Filters persist.","Refresh the board."],"images":[]},
         "proposedProductKnowledge":[],"lessons":[],"goalResults":[
         {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Filter shown"},
         {"goalId":"%s","verdict":"UNABLE_TO_TEST","comment":"Missing phone",
          "manualCheck":"Verify filter on phone"}]}""".formatted(first, second);
    final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt);
    assertThat(saved.version()).isEqualTo("implementation-v18");
    rejects(saved, reviewed);
    final String reply = reviewed.replace("{\"outcome\":", "{\"testingCommit\":\""
        + "a".repeat(40) + "\",\"outcome\":");
    final String unpublished = reviewed.replace("\"source\":\"" + "c".repeat(40) + "\",", "")
        .replace("\"target\":\"" + "b".repeat(40) + "\",", "");
    rejects(saved, unpublished);
    final ResponseContract v13 = contracts.priorPublication(goals);
    final String published = unpublished.replace("{\"outcome\":", "{\"testingCommit\":\""
        + "c".repeat(40) + "\",\"outcome\":");
    final ResponseContract restored = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
        "## Final reply (implementation-v13)\n" + v13.schema());
    assertThat(restored.validate(published)).isInstanceOf(PromptReply.Implementation.class);
    rejects(restored, unpublished);
    rejects(saved, published);
    final ResponseContract previous = SavedImplementation.withGoals(goals);
    final String historical = "## Final reply (implementation-v10)\n" + previous.schema();
    final ResponseContract recovered = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
        historical + "\n" + prompt);
    assertThat(recovered.validate(unpublished)).isEqualTo(previous.validate(unpublished));
    rejects(recovered, reply);
    assertThatThrownBy(() -> contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
        historical.replace("minItems\":2", "minItems\":1")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(GoalContract.goals(prompt, ReplyKind.IMPLEMENTATION)).isEqualTo(goals);
    assertThat(saved.validate(reply)).isEqualTo(contract.validate(reply));
    final ResponseContract identical = contracts.forGoals(ReplyKind.IMPLEMENTATION,
        Map.of(first, "Open settings", second, "Open settings"));
    assertThat(identical.validate(reply)).isInstanceOf(PromptReply.Implementation.class);
    final ObjectNode incomplete = ResponseContract.JSON.readValue(reply, ObjectNode.class);
    incomplete.withArray("goalResults").remove(1);
    rejects(identical, reply.replace(second.toString(), first.toString()), incomplete.toString());
    final String incorrect = reply.replace(first.toString(), UUID.randomUUID().toString());
    assertThat(saved.validateCorrection(incorrect, reply)).isEqualTo(saved.validate(reply));
    for (final String changed : List.of(reply.replace("Filter shown", "Different evidence"),
        reply.replace("a".repeat(40), "f".repeat(40)), reply.replace("AVERAGE", "UNKNOWN"),
        reply.replace("summary", "missing"), "{")) {
      assertThatThrownBy(() -> saved.validateCorrection(incorrect, changed))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
    rejects(saved, reply.replace(second.toString(), first.toString()),
        reply.replace(first.toString(), UUID.randomUUID().toString()),
        reply.replace("Opened settings", " "), reply.replace("Filter shown", " "),
        reply.replace("Verify filter on phone", ""),
        reply.substring(0, reply.indexOf("\"goalResults\"")) + "\"goalResults\":[]}",
        reply.substring(0, reply.indexOf(",\"goalResults\"")) + "}");
    assertThat(saved.validate(QUESTIONS)).isInstanceOf(PromptReply.Questions.class);
    final String none = reply.substring(0, reply.indexOf("\"goalResults\""))
        + "\"goalResults\":[]}";
    final ResponseContract empty = contracts.forGoals(ReplyKind.IMPLEMENTATION, Map.of());
    assertThat(empty.validate(none)).isInstanceOf(PromptReply.Implementation.class);
    rejects(empty, reply);
    final String oldReply = published.substring(0, published.indexOf(",\"goalResults\"")) + "}";
    final ResponseContract old = SavedImplementation.prior("implementation-v12");
    final String original = "## Final reply (" + old.version() + ")\n" + old.schema();
    assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, original).validate(oldReply))
        .isInstanceOfSatisfying(PromptReply.Implementation.class,
            work -> assertThat(work.goalResults()).isEmpty());
    rejects(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, original), unpublished);
  }

  @Test
  void failedGoalsRequireAnUnpublishedReplyAndCannotAuthorizeAPush() throws IOException {
    final UUID goal = UUID.randomUUID();
    final ResponseContract contract = contracts.forGoals(ReplyKind.IMPLEMENTATION,
        Map.of(goal, "Save settings"));
    final String result = """
        {"goalId":"%s","verdict":"FAILED","comment":"Still fails","expected":"Saved",
         "observed":"Timeout","repairs":"Retried after reconnecting"}""".formatted(goal);
    final String reply = """
        {"outcome":"implemented","summary":"Failed to save",
         "source":"cccccccccccccccccccccccccccccccccccccccc",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "report":{"excitement":"AVERAGE","paragraphs":["Saving settings.","Retry."],"images":[]},
         "proposedProductKnowledge":[],"lessons":[],"goalResults":[%s]}""".formatted(result);
    assertThat(contract.validate(reply)).isInstanceOfSatisfying(PromptReply.Implementation.class,
        work -> assertThat(work.testingCommit()).isEmpty());
    rejects(contract, reply.replace("\"summary\"", "\"testingCommit\":\"" + "c".repeat(40)
        + "\",\"summary\""));
    assertThat(contract.permitsPublication(List.of(ResponseContract.JSON.readTree(result))))
        .isFalse();
    assertThat(contract.permitsPublication(List.of())).isFalse();
  }

  @Test
  void resultShapesAreSpecificToTheOperation() {
    final String design = "{\"outcome\":\"designed\",\"designDocument\":\"# Plan\"}";
    final String implementation = """
        {"testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "outcome":"implemented","summary":"Verified layout",
         "report":{"excitement":"AVERAGE",
           "paragraphs":["Filters persist.","Refresh the board."],"images":[]},
         "proposedProductKnowledge":[],"lessons":[]}""";
    assertThat(contract(ReplyKind.DESIGN).validate(design))
        .isEqualTo(new PromptReply.Design("designed", "# Plan"));
    final ResponseContract current = contract(ReplyKind.IMPLEMENTATION);
    assertThat(current.version()).isEqualTo("implementation-v17");
    final PromptReply.Implementation result =
        (PromptReply.Implementation) current.validate(implementation);
    assertThat(result.summary()).isEqualTo("Verified layout");
    assertThat(result.proposedProductKnowledge()).isEmpty();
    assertThat(result.lessons()).isEmpty();
    rejects(current, design, implementation.replace(",\"lessons\":[]", ""),
        implementation.replace("\"proposedProductKnowledge\":[],", ""),
        implementation.replace("Verified layout", " "),
        implementation.replace("}", ",\"proposedMemories\":[]}"),
        implementation.replace("[]", "[{}]"),
        implementation.replace("}", ",\"proposedTestableGoals\":[]}"));
    final String merged = """
        {"outcome":"merged","summary":"Integrated","commits":["%s"]}""".formatted("a".repeat(40));
    assertThat(contract(ReplyKind.MERGE).validate(merged))
        .isInstanceOf(PromptReply.GitChange.class);
    assertThat(contract(ReplyKind.REVERT).validate(merged.replace("merged", "reverted")))
        .isInstanceOf(PromptReply.GitChange.class);
    rejects(contract(ReplyKind.REVERT), merged);
    rejects(contract(ReplyKind.MERGE), merged.replace("a".repeat(40), "guessed"), design);
  }

  @Test
  void acceptsOptionalVideoAndRecoversSavedScreenshotOnlyContracts() throws IOException {
    final ReplySchema schema = ReplySchema.read("implementation-v6")
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"));
    final ResponseContract old = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
        "## Final reply (implementation-v6)\n" + schema.json());
    final String image = schema.examples().getFirst();
    final String video = contracts.preview(ReplyKind.IMPLEMENTATION).examples().getFirst();
    final ResponseContract current = contract(ReplyKind.IMPLEMENTATION);
    assertThat(old.version()).isEqualTo("implementation-v6");
    final ReplySchema previous = ReplySchema.read("implementation-v7")
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"));
    final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
        "## Final reply (implementation-v7)\n" + previous.json());
    assertThat(saved.validate(image)).isEqualTo(old.validate(image));
    assertThat(((PromptReply.Implementation) current.validate(video)).report().orElseThrow()
        .video()).contains("Watch filters persist across navigation");
    rejects(old, previous.examples().getFirst(), video);
  }

  @Test
  void noChangesAcceptsASummaryButExcludesPublicReports() {
    final ResponseContract current = contract(ReplyKind.IMPLEMENTATION);
    final String reply = """
        {"outcome":"no_changes","summary":"Already supported.",
         "proposedProductKnowledge":[],"lessons":[]}""";
    assertThat(current.validate(reply)).isInstanceOfSatisfying(PromptReply.Implementation.class,
        result -> assertThat(result.report()).isEmpty());
    rejects(current, reply.replace("}", """
        ,"report":{"excitement":"AVERAGE","paragraphs":["Filters persist.","Refresh."],
        "images":[]}}"""));
  }

  @Test
  void validatesPublicContentAndPortableImageNames() {
    final ResponseContract current = contract(ReplyKind.IMPLEMENTATION);
    final String template = """
        {"testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "outcome":"implemented","summary":"Checked","proposedProductKnowledge":[],"lessons":[],
         "report":{"excitement":"EXCITING","paragraphs":[%s],"images":[%s]}}""";
    final String image = """
        {"file":"filters.png","alt":"Selected board categories"}""";
    final String pair = "\"Filters persist.\",\"Refresh the board.\"";
    final String valid = template.formatted(pair, image);
    final String four = String.join(",", image, image.replace("filters.png", "test.jpeg"),
        image.replace("filters", "one-2"), image.replace("filters.png", "other_3.jpg"));
    final PromptReply.Implementation parsed = (PromptReply.Implementation)
        current.validate(template.formatted(pair + "," + pair, four));
    assertThat(parsed.report().orElseThrow().images()).hasSize(4);
    assertThat(parsed.report().orElseThrow().paragraphs()).hasSize(4);
    assertThat(parsed.report().orElseThrow().excitement()).isEqualTo(Excitement.EXCITING);
    rejects(current, valid.replace("\"excitement\":\"EXCITING\",", ""),
        valid.replace("EXCITING", "UNKNOWN"), valid.replace("\"EXCITING\"", "null"));
    rejects(current, template.formatted("", ""), template.formatted("\"x\"", ""),
        template.formatted(pair + "," + pair + ",\"x\"", ""),
        template.formatted(pair, four + "," + image.replace("filters", "another")),
        template.formatted(pair, image + "," + image.replace("filters", "Filters")),
        valid.replace("Filters persist.", " "), valid.replace("Selected board categories", " "),
        valid.replace("report", "article"), valid.replace("images", "pictures"),
        valid.replace("alt", "comment"));
    for (final String file : List.of("../file.png", "/path.png", "D:\\\\file.png", "a/b.png",
        ".png", "x.png:alt", "filters.svg", "file.png.exe", "NUL.png", "CON.jpg", "")) {
      rejects(current, valid.replace("filters.png", file));
    }
  }

  @Test
  void removalsRequireEvidenceAndIndependentIdentitiesAcrossKinds() {
    final ResponseContract chat = contracts.withProposals(contracts.discussion(true, false, true),
        List.of(ENGINE), true);
    final ResponseContract ticket = contract(ReplyKind.IMPLEMENTATION);
    final ResponseContract tested = contracts.forGoals(ReplyKind.IMPLEMENTATION, Map.of());
    final UUID entry = UUID.randomUUID();
    final String removal = """
        {"operation":"remove","entryId":"%s","change":"Timer retired.",
         "reason":"No scheduled delivery.","evidence":"Revised brief, section 2"}""".formatted(entry);
    for (final ResponseContract contract : List.of(ticket, tested, chat)) {
      final String prefix = contract == chat ? "{\"answer\":\"Review\""
          : "{\"outcome\":\"no_changes\",\"summary\":\"Review\"";
      final String reply = prefix + (contract == tested ? ",\"goalResults\":[]" : "")
          + ",\"proposedProductKnowledge\":[" + removal
          + "],\"lessons\":[]}";
      final PromptReply result = contract.validate(reply);
      final List<KnowledgeChange> changes = result instanceof PromptReply.Answer answer
          ? answer.proposedProductKnowledge()
          : ((PromptReply.Implementation) result).proposedProductKnowledge();
      assertThat(changes).containsExactly(new KnowledgeChange.Remove(entry,
          "Timer retired.", "No scheduled delivery.", "Revised brief, section 2"));
      rejects(contract, reply.replace(entry.toString(), "123"),
          reply.replace("Timer retired.", " "), reply.replace("No scheduled delivery.", " "),
          reply.replace("evidence", "source"),
          reply.replace("\"remove\"", "\"remove\",\"content\":\"Replacement\""),
          reply.replace("\"lessons\":[]", "\"lessons\":[" + removal + "]"));
    }
  }

  @Test
  void restoresDirectPublicationContractsBeforeRemovals() throws IOException {
    final ResponseContract fixed = SavedImplementation.prior("implementation-v15");
    final ResponseContract goals = GoalContract.build(ReplyKind.IMPLEMENTATION,
        fixed.definition(), Map.of());
    assertThat(goals.version()).isEqualTo("implementation-v16");
    for (final ResponseContract original : List.of(fixed, goals)) {
      final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION,
          "## Final reply (" + original.version() + ")\n" + original.schema());
      final String reply = SavedImplementation.example("implementation-v15");
      assertThat(saved.schema()).isEqualTo(original.schema());
      saved.validate(original == goals ? reply.replaceFirst("\\{", "{\"goalResults\":[],") : reply);
    }
  }

  @Test
  void dropsOnlyTheSuggestionMissingItsEvidence() throws IOException {
    final ResponseContract contract = contract(ReplyKind.IMPLEMENTATION);
    final ObjectNode example = ResponseContract.JSON.readValue(
        ReplySchema.read("implementation-v17").examples().getFirst(), ObjectNode.class);
    for (final String field : List.of("evidence", "repositoryRelevance", "quote", "source",
        "justification")) {
      final boolean lesson = field.equals("evidence") || field.equals("repositoryRelevance");
      final ObjectNode reply = example.deepCopy();
      final ObjectNode item = (ObjectNode) reply.at(lesson ? "/lessons/0"
          : "/proposedProductKnowledge/0");
      item.remove(field);
      for (int attempt = 0; attempt < 2; attempt++) {
        final PromptReply.Implementation result =
            (PromptReply.Implementation) contract.validate(reply.toString());
        assertThat(result.lessons()).hasSize(lesson ? 0 : 1);
        assertThat(result.proposedProductKnowledge()).hasSize(lesson ? 1 : 0);
        item.put(field, "  ");
      }
    }
  }

  @Test
  void restoresPreEvidenceImplementationWithAndWithoutGoals() throws IOException {
    final ReplySchema schema = SavedImplementation.priorWorkflow("implementation-v10").withUsage();
    final ResponseContract goals = GoalContract.build(ReplyKind.IMPLEMENTATION,
        schema.json().deepCopy(), Map.of());
    final String example = schema.examples().getFirst();
    for (final ResponseContract original : List.of(goals, new ResponseContract(
        ReplyKind.IMPLEMENTATION, "implementation-v10", schema.json()))) {
      final String prompt = "## Final reply (" + original.version() + ")\n" + original.schema();
      final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt);
      final String reply = original == goals ? example.replaceFirst("\\{",
          "{\"goalResults\":[],") : example;
      assertThat(saved.schema()).isEqualTo(original.schema());
      assertThat(((PromptReply.Implementation) saved.validate(reply)).lessons()).hasSize(1);
    }
  }

  @Test
  void rejectsInvalidProposalFieldsAndDuplicateItems() {
    final ResponseContract current = contract(ReplyKind.IMPLEMENTATION);
    final String create = """
        {"operation":"create","summary":"Focus","content":"Preserve focus.","category":"UI",
         "quote":"Keep focus","source":"Description","justification":"Explicit focus request"}
        """;
    final String proposal = """
        {"operation":"update","entryId":"1b9c3425-0c19-4d25-9646-4f03c3f27c89",
         "summary":"Verify keyboard focus","content":"Inspect document.activeElement.",
         "evidence":"Lost focus on refresh. Checking the active element exposed the reset.",
         "repositoryRelevance":"Our board replaces rows on refresh.","category":"Testing"}""";
    final String reply = """
        {"testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "outcome":"implemented","summary":"Verified",
         "report":{"excitement":"UNEXCITING",
           "paragraphs":["Filters persist.","Refresh the board."],"images":[]},
         "proposedProductKnowledge":[%s],"lessons":[%s]}""";
    final String valid = reply.formatted(create, proposal);
    final PromptReply.Implementation parsed = (PromptReply.Implementation) current.validate(valid);
    assertThat(parsed.proposedProductKnowledge()).containsExactly(
        new KnowledgeChange.Create("Focus", "Preserve focus.", List.of("UI")));
    assertThat(((KnowledgeChange.Update) parsed.lessons().getFirst()).category())
        .isEqualTo("Testing");
    final String update = create.replace("create", "update")
        .replace("\"summary\"", "\"entryId\":\"1b9c3425-0c19-4d25-9646-4f03c3f27c89\",\"summary\"");
    assertThat(current.validate(reply.formatted(update, "")))
        .isInstanceOf(PromptReply.Implementation.class);
    rejects(current, valid.replace("entryId", "filename"),
        valid.replace("create", "delete"), valid.replace("Focus", " "),
        valid.replace("Preserve focus.", " "), valid.replace("UI", "a,b"),
        valid.replace("\"category\"", "\"filename\":\"a.md\",\"category\""),
        valid.replace("\"category\"", "\"entryId\":\"abc\",\"category\""),
        valid.replace("\"category\":\"UI\"", "\"categories\":[\"UI\"]"),
        valid.replace("\"category\":\"Testing\"", "\"addCategories\":[],\"removeCategories\":[]"),
        reply.formatted(update, proposal),
        reply.formatted(create, proposal.replace("Inspect document.activeElement.",
            "Preserve focus.")), reply.formatted("", proposal + "," + proposal));
    for (final String invalid : List.of("null", "\"\"", "\" \"", "\"UI, QA\"", "\"UI，QA\"",
        "[]", "[\"UI\",\"QA\"]", "\"UI\\nQA\"")) {
      rejects(current, valid.replace("\"UI\"", invalid), valid.replace("\"Testing\"", invalid));
    }
    rejects(current, valid.replace(",\"category\":\"UI\"", ""),
        valid.replace("\"category\":\"Testing\"", "\"missing\":true"));
  }

  @Test
  void recoversSavedImplementationsBeforeAndAfterProposalsWereRemoved() throws IOException {
    for (final String version : List.of("implementation-v1", "implementation-v2",
        "implementation-v3", "implementation-v4", "implementation-v5", "implementation-v6",
        "implementation-v7", "implementation-v8")) {
      final ReplySchema schema = ReplySchema.read(version)
          .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"));
      final String prompt = "## Final reply (" + version + ")\n" + schema.json() + "\nTicket";
      final ResponseContract saved = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt);
      assertThat(saved.version()).isEqualTo(version);
      final String example = schema.examples().getFirst();
      final PromptReply.Implementation reply = (PromptReply.Implementation) saved.validate(example);
      final String original = "Return one JSON object matching " + version + ".\n" + schema.json();
      assertThat(contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, original).validate(example))
          .isEqualTo(reply);
      assertThat(reply.proposedMemories()).hasSize(switch (version) {
        case "implementation-v1" -> 1;
        case "implementation-v3", "implementation-v5", "implementation-v6", "implementation-v7",
             "implementation-v8" -> 0;
        default -> 2;
      });
      assertThat(reply.proposedTestableGoals()).hasSize(
          version.endsWith("v1") || version.endsWith("v2") ? 1 : 0);
      final boolean hasReport = version.endsWith("v6") || version.endsWith("v7")
          || version.endsWith("v8");
      reply.report().ifPresent(report ->
          assertThat(report.excitement()).isEqualTo(Excitement.AVERAGE));
      assertThat(reply.report().isPresent()).isEqualTo(hasReport);
      final int changes = version.endsWith("v5") || hasReport ? 1 : 0;
      assertThat(reply.proposedProductKnowledge()).hasSize(changes);
      assertThat(reply.lessons()).hasSize(changes);
      assertThat(saved.validate(QUESTIONS)).isInstanceOf(PromptReply.Questions.class);
      rejects(contract(ReplyKind.IMPLEMENTATION), example);
    }
  }

  @Test
  void savedV2RepliesStillValidateMemoryUpdatesAgainstTheirOriginalContract() throws IOException {
    final String schema = ReplySchema.read("implementation-v2")
        .withWorkflowOutcomes(ReplySchema.read("questions-v1"), ReplySchema.read("failure-v1"))
        .json().toString();
    final String prompt = "Original task\n\nReturn one JSON object matching implementation-v2.\n"
        + schema;
    final ResponseContract contract = contracts.forSavedWorkflow(ReplyKind.IMPLEMENTATION, prompt);
    assertThat(contract.version()).isEqualTo("implementation-v2");
    final String updates = """
        {"outcome":"implemented","summary":"Verified","proposedTestableGoals":[],
         "proposedMemories":[{"operation":"update","filename":"layout.md","content":"CSS layout",
         "addCategories":["New"],"removeCategories":["Old"]}]}""";
    rejects(contract(ReplyKind.IMPLEMENTATION), updates);
    final PromptReply.Implementation reply = (PromptReply.Implementation) contract.validate(updates);
    assertThat(reply.proposedMemories()).containsExactly(
        new MemoryProposal.Update("layout.md", List.of("New"), List.of("Old"), "CSS layout"));
    rejects(contract, updates.replace("\"removeCategories\":[\"Old\"]",
            "\"categories\":[\"Old\"]"),
        updates.replace("\"Old\"", "\"new\""));
  }

  private ResponseContract contract(ReplyKind kind) {
    return contracts.forRequest(kind, List.of(ENGINE), List.of("Board"));
  }

  private static void rejects(ResponseContract contract, String... replies) {
    for (final String reply : replies) {
      assertThatThrownBy(() -> contract.validate(reply))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
  }
}

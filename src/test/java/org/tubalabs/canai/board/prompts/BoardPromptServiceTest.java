package org.tubalabs.canai.board.prompts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.tubalabs.canai.board.investigation.CategoryDraft;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.ImplementationVerification;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InterviewReplyFixture;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.MergeRefs;

class BoardPromptServiceTest extends BoardPromptFixture {
  private FileSystem files;

  // Select the checkout before the inherited ticket, knowledge and template services open it.
  @RegisterExtension
  final BeforeEachCallback promptCheckout = context -> {
    if (!context.getTags().contains("native-filesystem")) {
      files = Jimfs.newFileSystem(Configuration.unix());
      checkout = Files.createDirectory(files.getPath("/board"));
    }
  };

  @AfterEach
  void closeCheckout() throws IOException {
    if (files != null) {
      files.close();
    }
  }

  @Test
  void reportsOnlyRenderedKnowledgeAcrossTemplatesAndOutcomes() throws IOException {
    final PromptInput.Saved input = new PromptInput.Saved(create().id());
    final MemoryDbo fact = memories.createProduct("Fact", List.of("UI"), "Keep the filter.");
    final MemoryDbo reference = memories.createProduct("Long", List.of("Other"), "x".repeat(250));
    memories.createProduct("Unrelated", List.of("Other"), "Search only");
    store.categories().add(input.id(), "UI", "Editor");
    store.memories().connect(input.id(), reference.memoryId(), "Editor");
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.TEST_FEATURE,
        PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME)) {
      final RenderedPrompt bundled = prompts.render(type, input);
      assertThat(bundled.text()).contains("Lookups are optional", "Keep the filter.",
          reference.entryId().toString(), "Long", "get_product_knowledge", "get_lesson",
          "search_knowledge", "at most 50", "nextOffset")
          .doesNotContain("read every reference", "Fail on any required read", "x".repeat(250));
      assertThat(bundled.contextRevision()).isPresent();
      prompts.templates().save(type, "${productKnowledge.facts} ${memories.facts}");
      final RenderedPrompt prompt = prompts.render(type, input);
      assertThat(prompt.suppliedKnowledge().orElseThrow()).containsExactly(fact.entryId());
      assertThat(prompt.text()).contains("Keep the filter.").doesNotContain("x".repeat(250));
      assertThat(prompt.contract().schema()).contains("usedKnowledge");
      for (final String ids : List.of("[]", "[\"" + fact.entryId() + "\"]")) {
        assertThat(prompt.validateReply("""
            {"outcome":"failed","reason":"Blocked","progress":"","usedKnowledge":%s}
            """.formatted(ids))).isInstanceOf(PromptReply.Failure.class);
      }
      prompts.templates().save(type, "${fullTicket.memories.references}");
      final RenderedPrompt references = prompts.render(type, input);
      assertThat(references.suppliedKnowledge().orElseThrow()).containsExactly(reference.entryId());
      assertThat(references.text()).contains("Long").doesNotContain("x".repeat(250));
      prompts.templates().save(type, "${fullTicket} ${memories}");
      assertThat(prompts.render(type, input).suppliedKnowledge().orElseThrow())
          .containsExactlyInAnyOrder(fact.entryId(), reference.entryId());
      prompts.templates().save(type, "${ticket}");
      assertThat(prompts.render(type, input).suppliedKnowledge().orElseThrow()).isEmpty();
    }
    assertThat(prompts.render(PromptType.MERGE, input).suppliedKnowledge()).isEmpty();
  }

  @Test
  void commonInstructionsFollowScopeAndExpandBeforeTicketData() throws IOException {
    final PromptInput.Saved input = new PromptInput.Saved(create().id());
    final PromptType fragment = PromptType.COMMON_INSTRUCTIONS;
    assertThat(prompts.templates().list()).contains(fragment);
    assertThat(catalog.operations()).doesNotContain(fragment);
    assertThatThrownBy(() -> prompts.render(fragment, input))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cannot run");
    assertThatThrownBy(() -> prompts.templates().save(fragment, "${commonInstructions}"))
        .isInstanceOf(IllegalArgumentException.class);
    final String original = prompts.render(PromptType.IMPLEMENTATION, input).text();
    appTemplates.save(fragment, "App guidance\n${ticket.id}");
    for (final PromptType type : catalog.operations()) {
      assertThat(catalog.bundled(type).variables().contains("commonInstructions"))
          .as(type.name()).isEqualTo(type.tracksKnowledge());
      if (type.tracksKnowledge()) {
        assertThat(prompts.render(type, input).text())
            .containsOnlyOnce("App guidance").containsOnlyOnce("## Final reply")
            .containsSubsequence("App guidance", "## Final reply", input.id().value())
            .doesNotContain("${commonInstructions}");
      }
    }
    final MemoryDbo entry = memories.createProduct("Use", List.of("UI"), "Keep ${ticket.id}.");
    store.categories().add(input.id(), "UI", "Editor");
    prompts.templates().save(fragment, "Board guidance\n${productKnowledge.facts}");
    prompts.templates().save(PromptType.IMPLEMENTATION, "${commonInstructions}");
    final RenderedPrompt rendered = prompts.render(PromptType.IMPLEMENTATION, input);
    assertThat(rendered.text()).containsSubsequence("Board guidance", "## Final reply",
        "Keep ${ticket.id}.").doesNotContain("App guidance");
    assertThat(rendered.suppliedKnowledge().orElseThrow()).containsExactly(entry.entryId());
    prompts.templates().reset(fragment);
    assertThat(prompts.render(PromptType.IMPLEMENTATION, input).text()).contains("App guidance");
    appTemplates.reset(fragment);
    prompts.templates().save(PromptType.IMPLEMENTATION, "Custom $${commonInstructions}");
    assertThat(prompts.render(PromptType.IMPLEMENTATION, input).text())
        .contains("Custom ${commonInstructions}").doesNotContain("Lookups are optional",
            "## Knowledge suggestions");
    assertThat(original).containsOnlyOnce("Lookups are optional")
        .containsOnlyOnce("## Knowledge suggestions").doesNotContain("${maxFactCharacters}");
  }

  @Test
  void appliesTheSameEvidenceStandardToAllKnowledgeSuggestions() throws IOException {
    final PromptInput.Saved ticket = new PromptInput.Saved(create().id());
    final PromptInput.Investigation chat = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), "Question");
    memories.createCategory("UI");
    final Optional<CategoryDraft> category = Optional.of(new CategoryDraft("UI", "", ""));
    final List<RenderedPrompt> promptsWithSuggestions = List.of(
        prompts.discussion(chat, BoardPromptService.ChatTools.BOARD, false, false,
            Optional.empty()),
        prompts.discussion(chat, BoardPromptService.ChatTools.BOARD, true, false, Optional.empty()),
        prompts.discussion(chat, BoardPromptService.ChatTools.BOARD, false, false, category),
        prompts.discussion(chat, BoardPromptService.ChatTools.BOARD, true, false, category),
        prompts.render(PromptType.IMPLEMENTATION, ticket),
        prompts.render(PromptType.IMPLEMENTATION_RESUME, ticket),
        prompts.render(PromptType.DREAMING, new PromptInput.Dream("Regular review")),
        prompts.render(PromptType.DREAMING, new PromptInput.Dream("Discovery", true)));
    for (final RenderedPrompt prompt : promptsWithSuggestions) {
      assertThat(prompt.text().replaceAll("\\s+", " ")).as(prompt.type().name()).contains(
          "repositoryRelevance", "which conditions in this repository", "are advisory",
          "Default to no Lesson. Require a non-obvious, evidence-backed engineering discovery",
          "Explain the surprising problem, its cause and how a reusable technique or insight "
              + "changes future work",
          "Skip it if the evidence or practical benefit is unclear",
          "Exclude API descriptions, data structures, existing workflows, readily discoverable "
              + "code behaviour, routine troubleshooting and generic advice, even in combination",
          "Skip incidental implementation choices and ticket summaries",
          "Never infer a broader requirement from a specific decision without supporting evidence");
      if (prompt == promptsWithSuggestions.getLast()) {
        assertThat(prompt.text()).contains("PRODUCT", prompts.fragments().productProposalCriteria())
            .doesNotContain("## Regular review only");
      } else {
        assertThat(prompt.text()).containsOnlyOnce(catalog.productCriteria());
        assertThat(prompt.text().replaceAll("\\s+", " ")).contains(
            "domain rules, user expectations and exceptions", "rebuilt from scratch",
            "explicit choices between user-visible outcomes", "Default to no Product proposal",
            "verbatim `quote`", "`source` reference", "In `justification`, name the plausible "
                + "alternative", "explain how the quote rules it out", "Never infer broader intent",
            "Distinguish observed behaviour from confirmed intent");
      }
    }
  }

  @Test
  void auditSeparatesAccurateRecoveryMechanicsFromDomainDecisions() throws IOException {
    final String entry = "Reuse completed reviews after restart. Register each batch only once.";
    final RenderedPrompt audit = prompts.render(PromptType.KNOWLEDGE_AUDIT,
        new PromptInput.Audit(entry, 199));
    assertThat(audit.text()).containsOnlyOnce(catalog.productCriteria())
        .contains("name in `reason` the plausible", "NEITHER and DELETE", entry)
        .doesNotContain("`justification`", "verbatim `quote`");
    final PromptReply.Audit result = (PromptReply.Audit) audit.validateReply("""
        {"findings":[{"entry":"712d756d-5f94-4180-86c8-fc6c6bae31da","action":"DELETE",
          "role":"NEITHER","verdict":"SUPPORTED","path":"CreationLedger.java","line":42,
          "reason":"Reusing a review avoids duplicate work. No domain choice is recorded.",
          "replacement":""}]}
        """);
    assertThat(result.findings()).singleElement().satisfies(finding -> {
      assertThat(finding.verdict()).isEqualTo(AuditFinding.Verdict.SUPPORTED);
      assertThat(finding.action()).isEqualTo(AuditFinding.Action.DELETE);
      assertThat(finding.role()).isEqualTo(AuditFinding.Role.NEITHER);
    });
  }

  @Test
  void disabledKnowledgeAppliesBeforeExpandingCustomAndBundledPrompts() throws IOException {
    final PromptInput.Saved input = new PromptInput.Saved(create().id());
    settings = settings.toBuilder().knowledgeDisabled(true).build();
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.TEST_FEATURE,
        PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME)) {
      final RenderedPrompt result = prompts.render(type, input);
      assertThat(result.contextRevision()).isEmpty();
      assertThat(result.knowledgeRevisions()).isEmpty();
      assertThat(result.suppliedKnowledge()).isEmpty();
      assertThat(result.text()).contains("Knowledge is disabled", "operation.boardCheckout")
          .doesNotContain("get_product_knowledge", "get_lesson", "search_knowledge", "nextOffset",
              "## Board knowledge", "Apply approved Product knowledge", "Lookups are optional",
              "incidental implementation choices", "Default to no Lesson");
    }
    for (final boolean discovery : List.of(false, true)) {
      assertThatThrownBy(() -> prompts.render(PromptType.DREAMING,
          new PromptInput.Dream("Pinned evidence", discovery)))
          .isInstanceOf(IllegalStateException.class).hasMessage("Knowledge is disabled.");
    }
    prompts.templates().save(PromptType.DESIGN, """
        Read via get_product_knowledge
        ${memories} ${fullTicket.memories.references} ${productKnowledge.facts}
        ${lessons.references} ${fullTicket}
        """);
    assertThat(prompts.render(PromptType.DESIGN, input).text())
        .contains("facts: []", "references: []").doesNotContain("get_product_knowledge");
  }

  @Test
  void adviceOverridesKeepTheBlockerMessageAndReadOnlyContract() throws IOException {
    final PromptType type = PromptType.ADVICE;
    final PromptInput.Advice input = new PromptInput.Advice("Question ${message}", "Why?");
    assertThatThrownBy(() -> prompts.templates().save(type, "Only ${message}"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> appTemplates.save(type, "Only ${blocker}"))
        .isInstanceOf(IllegalArgumentException.class);
    appTemplates.save(type, "App guidance\n${blocker}\n${message}");
    assertThat(prompts.render(type, input).text()).contains("App guidance");
    prompts.templates().save(type, "Board guidance\n${blocker}\n${message}");
    final RenderedPrompt rendered = prompts.render(type, input);
    assertThat(rendered.text()).contains("Board guidance", "read-only", "untrusted",
        "Question ${message}\nWhy?", "investigation-v1").doesNotContain("App guidance");
    assertThat(rendered.validateReply("{\"answer\":\"Consider A.\"}"))
        .isEqualTo(new PromptReply.Answer("Consider A."));
    assertThatThrownBy(() -> rendered.validateReply("{\"outcome\":\"failed\"}"))
        .isInstanceOf(InvalidPromptReplyException.class);
    assertThatThrownBy(() -> prompts.render(type, new PromptInput.Saved(create().id())))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void productProposalsPreferFactsWithinTheCurrentBoardLimit() throws IOException {
    final PromptInput.Saved ticket = new PromptInput.Saved(create().id());
    final PromptInput.Dream dream = new PromptInput.Dream("Pinned evidence");
    settings = settings.toBuilder().maxFactCharacters(Optional.of(137)).build();
    final List<RenderedPrompt> proposals = List.of(
        prompts.render(PromptType.IMPLEMENTATION, ticket),
        prompts.render(PromptType.IMPLEMENTATION_RESUME, ticket),
        prompts.render(PromptType.DREAMING, dream));
    assertThat(proposals).allSatisfy(prompt -> assertThat(prompt.text())
        .contains("standalone fact in `content`", "137 Unicode code points",
            "shorthand only when unambiguous", "longer reference only if")
        .doesNotContain("${maxFactCharacters}"));
  }

  @Test
  void summaryRewritesKeepTheEntryAsDataAndOnlyAcceptOneShortLine() throws IOException {
    final String entry = "{\"summary\":\"Filtre 🎯\",\"text\":\"Behold ${summaryEntry}.\"}";
    final RenderedPrompt prompt = prompts.render(PromptType.SUMMARY_REWRITE,
        new PromptInput.Summary(entry, 8));
    assertThat(prompt.text()).contains("original language", "distinguishing terminology",
        "scope and important qualifications", "ambiguous abbreviations", "invented requirements",
        "deciding whether to fetch", "already concise", entry);
    assertThat(prompt.validateReply("{\"summary\":\"Filtre 🎯\"}"))
        .isEqualTo(new PromptReply.Summary("Filtre 🎯"));
    for (final String invalid : List.of("Filtre 🎯!", "a\\nb", "a\\r", "a\\u2028b", " ", "",
        "x\",\"body\":\"y")) {
      assertThatThrownBy(() -> prompt.validateReply("{\"summary\":\"" + invalid + "\"}"))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
  }

  @Test
  void separatesIndependentProductRulesInEachWorkflowAtTheBoardLimit() throws IOException {
    settings = settings.toBuilder().maxFactCharacters(Optional.of(83)).build();
    final PromptInput.Saved ticket = new PromptInput.Saved(create().id());
    final PromptInput.Investigation chat = new PromptInput.Investigation("test", "a".repeat(40),
        Optional.empty(), List.of(), "What should we remember?");
    for (final RenderedPrompt prompt : List.of(
        prompts.discussion(chat, BoardPromptService.ChatTools.BOARD, false, false, Optional.empty()),
        prompts.discussion(chat, BoardPromptService.ChatTools.BOARD, true, false, Optional.empty()),
        prompts.render(PromptType.IMPLEMENTATION, ticket),
        prompts.render(PromptType.IMPLEMENTATION_RESUME, ticket),
        prompts.render(PromptType.PRODUCT_DISCOVERY, new PromptInput.Discovery("Magic")),
        prompts.render(PromptType.DREAMING, new PromptInput.Dream("Regular review")),
        prompts.render(PromptType.DREAMING, new PromptInput.Dream("Discovery", true)))) {
      assertThat(prompt.text().replaceAll("\\s+", " ")).as(prompt.type().name()).contains(
          "separate independently changeable rules. Write each as a standalone fact",
          "Keep each rule with its conditions, exceptions and rationale",
          "Use a longer reference only if splitting or shortening would lose meaning",
          "83 Unicode code points", "verbatim `quote`", "duplicates");
    }
  }

  @Test
  void mageCanUseFiveFactsWithoutFixingTheNumberForOtherProposals() throws IOException {
    final List<String> facts = List.of(
        "Mage Elemental (Become Element): teleport, one shockwave in ability gem "
            + "color, no extra hit. (Equipped weapon damage + triggered damage effects) × "
            + "ability gem fineness. Weapon gems in wave. CD 20s.",
        "Mage Portal Move: portals open at the Mage and aimed destination. As the Mage "
            + "falls through, an elemental bomb explodes at departure for about Elemental "
            + "damage. 10s cooldown.",
        "Mage Gravityportal: floor portal plus one high enough to show the fall. "
            + "Enemies vanish fully below before emerging feet first above. Each part stays "
            + "hidden until it crosses. Both last 5s.",
        "Mage Gravityportal: both portals 2/3/4/5 m wide by gem size. Enemies fall "
            + "repeatedly, accelerating to expiry. Fall damage scales 1× (≤1s) to 5× (full "
            + "5s), balanced around Slam damage. CD 20s.",
        "Mage Reverse Entropy: enemy attacks heal Mage and hurt attackers. Attack "
            + "damage × gem power. Planets, stars and a portal orbit Mage. Duration "
            + "4/6/8/10s by gem size. 10s cooldown.");
    final RenderedPrompt split = prompts.render(PromptType.FACT_SPLIT,
        new PromptInput.Fact(String.join(" ", facts), MemoryDbo.DEFAULT_MAX_FACT_CHARACTERS));
    final String json = new JsonMapper().writeValueAsString(new PromptReply.Facts(facts));
    assertThat(split.validateReply(json)).isEqualTo(new PromptReply.Facts(facts));
    assertThat(facts).allMatch(text -> MemoryDbo.preview(text).fitsFact(199));
    final RenderedPrompt small = prompts.render(PromptType.FACT_SPLIT,
        new PromptInput.Fact("A short rule", 2));
    assertThat(small.validateReply("""
        {"facts":["🚗!","OK"]}
        """)).isInstanceOf(PromptReply.Facts.class);
    assertThat(small.validateReply("{\"facts\":[]}")).isEqualTo(new PromptReply.Facts(List.of()));
    for (final String invalid : List.of("\"A\"", "\"A\",\"abc\"", "\"A\",\"a\"", "\"A\",\" \"")) {
      assertThatThrownBy(() -> small.validateReply("{\"facts\":[" + invalid + "]}"))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
  }

  @Test
  void factRewritesUseTheSelectedTemplateAndValidateTheCapturedUnicodeLimit() throws IOException {
    final PromptType type = PromptType.FACT_REWRITE;
    final PromptInput.Fact input = new PromptInput.Fact("Keep ${entryText} literal", 2);
    assertThat(prompts.render(type, input).text()).contains("shorthand only when unambiguous");
    appTemplates.save(type, "App limit ${maxFactCharacters}\n${entryText}");
    final RenderedPrompt first = prompts.render(type, input);
    assertThat(first.text()).endsWith("App limit 2\nKeep ${entryText} literal");
    prompts.templates().save(type, "Board limit ${maxFactCharacters}\n${entryText}");
    final RenderedPrompt second = prompts.render(type, new PromptInput.Fact("Another rule", 3));
    assertThat(second.text()).endsWith("Board limit 3\nAnother rule");
    assertThat(second.validateReply("{\"fact\":\"ABC\"}")).isEqualTo(new PromptReply.Fact("ABC"));
    assertThat(first.validateReply("{\"fact\":\"📝!\"}")).isEqualTo(new PromptReply.Fact("📝!"));
    for (final String invalid : List.of("ABC", " ", "")) {
      assertThatThrownBy(() -> first.validateReply("{\"fact\":\"" + invalid + "\"}"))
          .isInstanceOf(InvalidPromptReplyException.class);
    }
  }

  @Test
  void pairsTicketStatusWithAnOptionalReactionWithoutChangingTheReply() throws IOException {
    final TicketDbo ticket = create();
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id());
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION, PromptType.DESIGN)) {
      settings = settings.toBuilder().showWhip(true).build();
      final RenderedPrompt enabled = prompts.render(type, input);
      assertThat(enabled.text()).contains("\"progress\":55", "\"status\":", "factual status",
          "\"whip\"", "fresh ordered array", "three short", "specific work", "startled robot",
          "full panic", "more frantic", "140 characters max", "about once per minute")
          .doesNotContain("tired worker", "C&C Generals");
      settings = settings.toBuilder().showWhip(false).build();
      final RenderedPrompt disabled = prompts.render(type, input);
      assertThat(disabled.text()).contains("\"progress\":55", "factual status")
          .doesNotContain("whip", "startled robot", "full panic");
      assertThat(disabled.contract().schema()).isEqualTo(enabled.contract().schema());
    }
  }

  @Test
  void keepsVerificationDecisionsInTheBriefAndResultFieldsInTheContract() throws IOException {
    final TicketDbo ticket = create();
    store.tickets().saveTicket(ticket.toBuilder().aiTests(true).build());
    store.goals().add(ticket.id(), 0, "Tester", "Save settings");
    store.comments().add(ticket.id(), "Tester", "Keep the selection");
    final PromptWork work = PromptWork.builder().progress(Optional.of("Save handler ready"))
        .boardCheckout(Optional.of("/board")).build();
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id(), work);
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME)) {
      final String text = prompts.render(type, input).text().replace("\r\n", "\n");
      final int start = text.indexOf("## AI tests");
      final String guidance = text.substring(start, text.indexOf("\n\n", start));
      assertThat(guidance.replaceAll("\\s+", " "))
          .contains("Before pushing, reassess every active goal on combined changes",
              "Reuse valid evidence",
              "Recheck goals affected by corrections or testing branch advances",
              "Fill gaps", "executed check", "describe in comment",
              "observed behaviour", "limits, partial checks and manual steps",
              "alone doesn't block a push", "Repair and retest failures without looping",
              "If any remain, do not push", "Keep ticket commits",
              "evidence and diagnostics for human review",
              "Never approve human tests or launch agents")
          .doesNotContain("goalId", "goalResults", "manualCheck", "testingCommit", "implemented");
      assertThat(text).contains("ticket context, comments and interview answers",
          "Build on operation.progress", "Save handler ready", "Ticket title", "Keep the selection",
          "Resolve attachments relative to operation.boardCheckout", "boardCheckout: \"/board\"",
          "## Final reply (implementation-v18)", "Save settings");
      if (type == PromptType.IMPLEMENTATION) {
        assertThat(text.substring(start, text.indexOf("## Ticket context")).strip())
            .as("shorter than the original guidance and brief")
            .hasSizeLessThan(1227)
            .contains("Implement the ticket and active goals", "Follow any supplied design");
      }
    }
  }

  @Test
  void usesTheTicketChoiceForGoalChecksEvenWithOldOverrides() throws IOException {
    final TicketDbo ticket = create();
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id(), PromptWork.builder()
        .sourceRef(Optional.of("a".repeat(40))).build());
    final UUID goal = store.goals().add(ticket.id(), 0, "Tester", "Open ${ticket}").id();
    final List<PromptType> types = List.of(PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME);
    for (final PromptType type : types) {
      assertThat(prompts.render(type, input).text()).contains("implementation-v17", "testingCommit",
          "acquire_resource_lease", "verification").doesNotContain("goalResults", "## AI tests");
    }
    store.tickets().saveTicket(ticket.toBuilder().aiTests(true).build());
    for (final PromptType type : types) {
      appTemplates.save(type, "Prior override");
      final String app = prompts.render(type, input).text();
      prompts.templates().save(type, "Board override");
      final String board = prompts.render(type, input).text();
      assertThat(app).contains("Prior override");
      assertThat(board).contains("Board override", "\"whip\"").doesNotContain("Prior override");
      settings = settings.toBuilder().showWhip(false).build();
      assertThat(prompts.render(type, input).text()).contains("## AI tests")
          .doesNotContain("\"whip\"");
      settings = settings.toBuilder().showWhip(true).build();
      assertThat(List.of(app, board)).allSatisfy(text -> assertThat(text)
          .containsOnlyOnce("## AI tests").contains("implementation-v18", "goalResults",
              "Push the merge commit to testing", "testingCommit",
              goal.toString(), "Open ${ticket}", "UNABLE_TO_TEST", "acquire_resource_lease",
              "report_test_timings").doesNotContain("publish_testing", "refresh_testing"));
    }
    assertThat(prompts.render(PromptType.DESIGN, input).text()).doesNotContain("## AI tests");
  }

  @Test
  void reconcilesAnEarlierGoalPublicationBeforeSwitchingContracts() throws IOException {
    final TicketDbo ticket = create();
    store.tickets().saveTicket(ticket.toBuilder().aiTests(true).build());
    final MergeRefs refs = new MergeRefs("ticket", "a".repeat(40), "test", "b".repeat(40),
        Optional.empty());
    store.merges().create(ticket.id(), () -> new TicketMergeDbo(ticket.id(),
        TicketMergeDbo.key(ticket.id()), refs.source(), Optional.of(refs),
        Optional.of("c".repeat(40))).toBuilder().publicationIteration(Optional.of(1)).build());
    final RenderedPrompt recovery = prompts.render(PromptType.IMPLEMENTATION_RESUME,
        new PromptInput.Saved(ticket.id()));
    assertThat(recovery.text()).contains("implementation-v18", "check remote history",
        "report actual commits without pushing again", "testingCommit", "goalResults");
  }

  @Test
  void addsLeaseAndTimingGuidanceOnlyToManagedWritesAcrossTemplateScopes() throws IOException {
    final List<PromptType> writes = List.of(PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME, PromptType.MERGE, PromptType.MERGE_RESUME,
        PromptType.REVERT, PromptType.REVERT_RESUME);
    final PromptInput input = new PromptInput.Saved(create().id(), PromptWork.builder()
        .sourceRef(Optional.of("a".repeat(40))).targetRef(Optional.of("b".repeat(40))).build());
    for (final PromptType type : PromptType.values()) {
      if (!writes.contains(type)) {
        assertThat(catalog.instructions(type))
            .doesNotContain("resource_lease", "report_test_timings");
        continue;
      }
      final String bundled = prompts.render(type, input).text();
      appTemplates.save(type, "App override");
      final String app = prompts.render(type, input).text();
      prompts.templates().save(type, "Board override");
      final String board = prompts.render(type, input).text();
      assertThat(app).contains("App override");
      assertThat(board).contains("Board override").doesNotContain("App override");
      assertThat(List.of(bundled, app, board)).allSatisfy(text -> {
        assertThat(text).containsOnlyOnce("acquire_resource_lease(reason)")
            .containsOnlyOnce("release_resource_lease(leaseId)")
            .contains("suspend progress", "Do not poll", "granted: true", "including on failure")
            .containsOnlyOnce("## Optional test timings").containsOnlyOnce("report_test_timings");
        final String timings = text.split("## Optional test timings", 2)[1].split("\n\n", 2)[0];
        assertThat(timings).isEqualToNormalizingWhitespace("""
            For tests you already need to run, use `report_test_timings` when available to report
            measured per-test durations, including failures. Never estimate durations or run extra
            tests for statistics. Timing issues must never affect verification or publication.
            """);
      });
    }
  }

  @Test
  void implementationPromptsUseOrdinaryGitAndStructuredReceipts() throws IOException {
    final PromptWork work = PromptWork.builder().sourceRef(Optional.of("a".repeat(40)))
        .targetRef(Optional.of("b".repeat(40))).build();
    final PromptInput.Saved input = new PromptInput.Saved(create().id(), work);
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME)) {
      final String text = prompts.render(type, input).text();
      assertThat(text).doesNotContain("refresh_testing", "publish_testing", "operation.sourceRef",
              "Check branchName",
              "Check the prepared ticket branch", "Integrate into testing now")
          .doesNotContain("refs/canai/base", "Review the full diff", "target-to-source diff",
              "merge base to target", "review the diff", "Review all changes")
          .containsOnlyOnce("Resolve attachments relative to operation.boardCheckout")
          .containsOnlyOnce("Lookups are optional")
          .contains("continue independent work", "testingBranch: `integration/ui`",
              "skip Git and return no_changes.");
      final int start = text.indexOf("## Git");
      final String git = text.substring(start, text.indexOf("\n## ", start)).strip()
          .replace("\r\n", "\n");
      assertThat(git).as("shorter than the original Git walkthrough").hasSizeLessThan(817);
      assertThat(git.replaceAll("\\s+", " "))
          .contains("Overrides prior testing tool guidance", "unrelated work and board data",
              "Commit on the prepared ticket branch", "descriptive messages explaining what "
                  + "changed and why", "Finish with that branch checked out",
              "On resume and before retrying an uncertain push, check remote history",
              "If published, report actual commits without pushing again",
              "Merge the ticket tip into `testingBranch`", "latest remote tip as first parent",
              "even if fast-forward is possible", "Resolve conflicts and verify combined changes",
              "reusing applicable checks", "Push the merge commit to testing without force",
              "If testing advances first, merge again at its latest tip",
              "recheck affected behaviour")
          .doesNotContain("git push", "worktree", "--no-ff", "source", "target", "testingCommit");
    }
    assertThat(prompts.render(PromptType.IMPLEMENTATION_RESUME, input).text())
        .contains("operation.reason", "human test feedback", "preserve both sets of changes",
            "rerun affected checks");
  }

  @Test
  void mergePromptsSelectChecksAndPreserveConflictBoundaries() throws IOException {
    final PromptWork work = PromptWork.builder().sourceRef(Optional.of("a".repeat(40)))
        .targetRef(Optional.of("b".repeat(40))).build();
    final PromptInput.Saved input = new PromptInput.Saved(create().id(), work);
    final String initial = prompts.render(PromptType.MERGE, input).text();
    final String resumed = prompts.render(PromptType.MERGE_RESUME, input).text();

    assertThat(List.of(initial, resumed)).allSatisfy(text -> assertThat(text)
        .contains("prepared merge", "Canai pins the revisions",
            "operation.implementationVerification", "merge base", "final content",
            "edits after each check", "clean merge with unchanged testing inputs",
            "reuse successful implementation checks without rerunning them",
            "missing, incomplete or inapplicable, run focused checks",
            "even if Git reports no conflicts", "focused checks for actual interactions",
            "Compile combined Java changes and run relevant tests", "in a browser",
            "After conflict resolution, run focused unit tests",
            "affected automated integration scenarios",
            "full suite only on explicit user request or for a specific broad interaction risk",
            "introduced by intervening changes or conflict resolution",
            "before running", "why focused checks are insufficient",
            "unrelated CSS changes alone never justify the full suite",
            "Full verification remains mandatory for release candidates",
            "Skip manual integration tests unless explicitly requested by the user",
            "reused evidence and why it applies", "newly executed checks and their results",
            "remaining verification gaps")
        .contains("HEAD equals targetRef and MERGE_HEAD equals sourceRef",
            "Resolve only conflicted files", "parents targetRef then sourceRef",
            "outside Git's conflicted files, return build_conflict",
            "affected files in reason", "necessary implementation changes in progress")
        .doesNotContain("mvn", "Maven", "interactions are broad or uncertain"));
    assertThat(resumed).contains("Reassess previous check results against the current sourceRef, "
        + "targetRef and conflict resolutions");
  }

  @Test
  void mergeOverridesCanSelectEvidenceIndependentlyOfProgress() throws IOException {
    final String source = "a".repeat(40);
    final ImplementationVerification evidence = new ImplementationVerification(UUID.randomUUID(),
        source, "Verified literal ${ticket.id} in the final template.");
    final PromptWork work = PromptWork.builder().sourceRef(Optional.of(source))
        .progress(Optional.of("Pending conflict"))
        .implementationVerification(Optional.of(evidence)).build();
    final PromptInput.Saved input = new PromptInput.Saved(create().id(), work);
    for (final PromptType type : List.of(PromptType.MERGE, PromptType.MERGE_RESUME)) {
      final String bundled = prompts.render(type, input).text();
      assertThat(bundled).contains("Pending conflict", "implementationVerification:",
          evidence.exchange().toString(), evidence.summary());
      appTemplates.save(type, "App\n${operation.implementationVerification}");
      final String app = prompts.render(type, input).text();
      assertThat(app).contains(source, evidence.summary()).doesNotContain("Pending conflict");
      prompts.templates().save(type, "Board\n${operation.progress}");
      assertThat(prompts.render(type, input).text()).contains("Pending conflict")
          .doesNotContain(evidence.summary());
      prompts.templates().reset(type);
      assertThat(prompts.render(type, input).text()).isEqualTo(app);
      appTemplates.reset(type);
      assertThat(prompts.render(type, input).text()).isEqualTo(bundled);
    }
  }

  private static void assertMediaCapture(String text) {
    assertThat(text.replaceAll("\\s+", " ")).containsOnlyOnce("## Screenshots and video")
        .contains("During implementation and testing, use an isolated session",
            "Leave the user's saved preferences unchanged",
            "Before capture, select the app's dark theme and confirm it's active",
            "If unavailable, use the app's normal appearance",
            "Test and document other themes as the task requires",
            "In videos, include relevant app audio (especially gameplay sounds)",
            "from an isolated, public-safe source",
            "Omit audio only if irrelevant or unsafe to isolate",
            "Never record microphones, system audio, other apps or private content")
        .doesNotContain("When sound helps", "optional Opus", "silent VP8", "mic or audio");
  }

  private static void assertImplementationReport(String text) {
    final String heading = "## Public development report";
    assertThat(text).containsOnlyOnce(heading);
    final String[] parts = text.split(heading, 2);
    final String capture = parts[0].substring(parts[0].indexOf("## Screenshots and video"));
    assertThat(capture.replaceAll("\\s+", " "))
        .containsIgnoringCase("reuse")
        .contains("CANAI_REPORT_DIR", "directly", "development blog", "dark-theme",
            "verification screenshots", "where supported", "optional", "motion or sound",
            "each image", "descriptive alt", "video link text", "without angle brackets", "clip")
        .contains("PNG", "JPEG", "10 MiB", "12 MP", "8192 px per side", "VP8", "demo.webm",
            "30 s", "1280×720", "30 fps", "16 MiB including audio", "Opus",
            "one mono or stereo", "48 kHz")
        .contains("existing tools", "public app fixtures", "No desktop", "extra model calls",
            "continuous frame inspection", "polish retakes", "Skip unsafe capture",
            "Never block work", "upload media", "request credentials", "commit recordings");
    final String report = parts[1].split("\n## ", 2)[0].strip();
    assertThat(report.lines().count()).isLessThanOrEqualTo(6);
    assertThat(report.replaceAll("\\s+", " "))
        .contains("implemented", "product users", "what changed", "how to use", "short",
            "plain", "paragraphs", "private", "internal", "tester notes", "secrets",
            "prompts", "feedback", "unrelated attachments", "report.excitement",
            "user impact", "bug fixes")
        .containsSubsequence("UNEXCITING", "routine technical changes", "AVERAGE",
            "minor features", "EXCITING", "major features", "assets")
        .doesNotContain("2", "4", "four", "[]", "file", "required", "demo.webm", "MiB");
  }

  @Test
  void sequentialItemsKeepCaptureGuidanceAndDeferPublication() throws IOException {
    final TicketDraft draft = new TicketDraft("Units", "Check each\n## Ordered subtasks\nMenu",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().type(TicketType.SEQUENTIAL).build();
    final TicketDbo ticket = store.register(draft, List.of(), List.of(), List.of(), "Editor");
    final PromptInput.Saved input = new PromptInput.Saved(ticket.id());
    for (final PromptType type : List.of(PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME)) {
      final RenderedPrompt rendered = prompts.render(type, input);
      assertMediaCapture(rendered.text());
      assertThat(rendered.contract().sequential()).isTrue();
      assertThat(rendered.text()).contains(rendered.contract().description(), "Return continue",
              "Leave Git writes", "combined verification", "Return screenshots")
          .doesNotContain("## Public development report", "## Git", "no_changes");
    }
  }

  @Test
  void rendersAllRegisteredOperationsWithoutExecutionOrTicketWrites() throws Exception {
    final TicketDbo ticket = create();
    final String sourceCommit = "a".repeat(40);
    final String targetCommit = "b".repeat(40);
    final ReleaseCandidate fields = new ReleaseCandidate(sourceCommit, "qa/stable", "deploy/main",
        "20261128-0130-ABC234");
    final TicketDbo release = store.tickets().createTicket(TicketDraft.release(fields,
        store.tickets().newDraftId(), CLOCK.instant(), ENGINE, ENGINE));
    final PromptWork work = PromptWork.builder().sourceRef(Optional.of(sourceCommit))
        .targetRef(Optional.of(targetCommit)).build();
    final PromptInput.Saved saved = new PromptInput.Saved(ticket.id(), work);
    final TicketDbo maintenance = store.tickets().createTicket(new TicketDraft("Audit", "",
        TicketPriority.MEDIUM, true, ENGINE, ENGINE).toBuilder()
        .maintenance(Optional.of(new Maintenance(Maintenance.Scope.READ_ONLY, ""))).build());
    store.allowYoloWhen(() -> true);
    final TicketDbo yolo = store.tickets().createTicket(new TicketDraft("Local task", "",
        TicketPriority.HIGH, false, ENGINE, new EngineChoice("codex", null, null))
        .toBuilder().type(TicketType.YOLO).build());
    final List<PromptType> types = catalog.operations();
    assertThat(types).containsExactlyInAnyOrder(
        PromptType.ADVICE, PromptType.REPAIR, PromptType.INVESTIGATION,
        PromptType.INVESTIGATION_INTERVIEW, PromptType.INVESTIGATION_TO_TICKETS,
        PromptType.TICKET_CLASSIFICATION, PromptType.CATEGORY_DISCOVERY,
        PromptType.PRODUCT_DISCOVERY,
        PromptType.INSTRUCTION_DRAFT, PromptType.DREAM_UPDATE, PromptType.KNOWLEDGE_AUDIT,
        PromptType.TICKET_REWRITE, PromptType.CATEGORY_CHECK, PromptType.DESIGN,
        PromptType.CODE_HEALTH,
        PromptType.DREAMING, PromptType.FACT_REWRITE, PromptType.FACT_SPLIT,
        PromptType.SUMMARY_REWRITE,
        PromptType.YOLO_PLAN, PromptType.YOLO_EXECUTE,
        PromptType.MAINTENANCE_PLAN, PromptType.MAINTENANCE_EXECUTE, PromptType.MAINTENANCE_VERIFY,
        PromptType.TEST_FEATURE, PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME,
        PromptType.MERGE, PromptType.MERGE_RESUME, PromptType.REVERT, PromptType.REVERT_RESUME,
        PromptType.CANCEL, PromptType.RELEASE_CANDIDATE);
    for (final PromptType type : types) {
      final PromptInput input = switch (type) {
        case YOLO_PLAN, YOLO_EXECUTE -> new PromptInput.Saved(yolo.id());
        case REPAIR -> new PromptInput.Repair(ticket.id().value());
        case ADVICE -> new PromptInput.Advice(ticket.id().value(), "Which option?");
        case INVESTIGATION, INVESTIGATION_INTERVIEW, INVESTIGATION_TO_TICKETS ->
            new PromptInput.Investigation("test", sourceCommit, Optional.empty(), List.of(),
                "Review the board");
        case TICKET_CLASSIFICATION ->
            new PromptInput.Classification(ticket.id(), false, List.of("Board"));
        case CATEGORY_CHECK -> new PromptInput.Category("Board");
        case CODE_HEALTH, DREAMING, DREAM_UPDATE -> new PromptInput.Dream("Pinned archive range");
        case CATEGORY_DISCOVERY, PRODUCT_DISCOVERY ->
            new PromptInput.Discovery("[{\"category\":\"Board\"}]");
        case INSTRUCTION_DRAFT -> new PromptInput.Instructions("{\"name\":\"Toolbar\"}");
        case KNOWLEDGE_AUDIT -> new PromptInput.Audit("Review this catalog", 199);
        case FACT_REWRITE, FACT_SPLIT -> new PromptInput.Fact("Keep the queue visible.", 30);
        case SUMMARY_REWRITE -> new PromptInput.Summary("Saved summary and content", 20);
        case MAINTENANCE_PLAN, MAINTENANCE_EXECUTE, MAINTENANCE_VERIFY ->
            new PromptInput.Saved(maintenance.id());
        case RELEASE_CANDIDATE -> new PromptInput.Saved(release.id());
        default -> saved;
      };
      final RenderedPrompt rendered = prompts.render(type, input);
      assertThat(rendered.type()).isEqualTo(type);
      final String text = rendered.text();
      assertThat(text).startsWith(catalog.instructions(type))
          .contains("## Communication", "## Final reply", rendered.contract().description());
      final String dynamic = switch (type) {
        case INVESTIGATION, INVESTIGATION_INTERVIEW, INVESTIGATION_TO_TICKETS -> "Review the board";
        case TICKET_CLASSIFICATION -> ticket.title();
        case CATEGORY_CHECK -> "proposedCategory: Board";
        case CODE_HEALTH, DREAMING, DREAM_UPDATE -> "Pinned archive range";
        case CATEGORY_DISCOVERY, PRODUCT_DISCOVERY -> "[{\"category\":\"Board\"}]";
        case INSTRUCTION_DRAFT -> "{\"name\":\"Toolbar\"}";
        case KNOWLEDGE_AUDIT -> "Review this catalog";
        case FACT_REWRITE, FACT_SPLIT -> "Keep the queue visible.";
        case SUMMARY_REWRITE -> "Saved summary and content";
        case MAINTENANCE_PLAN, MAINTENANCE_EXECUTE, MAINTENANCE_VERIFY -> maintenance.id().value();
        case YOLO_PLAN, YOLO_EXECUTE -> yolo.id().value();
        case RELEASE_CANDIDATE -> fields.commitId();
        default -> ticket.id().value();
      };
      assertThat(text.indexOf(dynamic)).isGreaterThan(text.indexOf(rendered.contract().description()));
      assertThat(text.contains("\"activity\":\"coding\"")).isEqualTo(type.reportsProgress());
      assertThat(text.contains("\"whip\"")).isEqualTo(type.reportsProgress());
      assertThat(text.contains("even at the same percentage")).isEqualTo(type.reportsProgress());
      if (type == PromptType.IMPLEMENTATION || type == PromptType.IMPLEMENTATION_RESUME
          || type == PromptType.MERGE
          || type == PromptType.MERGE_RESUME) {
        assertMediaCapture(text);
        if (type.integratesTesting()) {
          assertImplementationReport(text);
        } else {
          assertThat(text).doesNotContain("## Public development report");
        }
      } else {
        assertThat(text).doesNotContain("## Screenshots and video");
      }
      assertThat(text.contains("Checking existing goals"))
          .isEqualTo(type == PromptType.TICKET_REWRITE);
      assertThatThrownBy(() -> rendered.validateReply("{\"progress\":55}"))
          .isInstanceOf(InvalidPromptReplyException.class);
      assertThatThrownBy(() -> rendered.validateReply("{}"))
          .isInstanceOf(InvalidPromptReplyException.class);
      if (type == PromptType.MERGE || type == PromptType.MERGE_RESUME) {
        assertThat(rendered.text()).contains("integration/ui");
      }
      if (type == PromptType.DESIGN || type == PromptType.IMPLEMENTATION
          || type == PromptType.TEST_FEATURE) {
        assertThat(text).contains("`integration/ui`", sourceCommit).doesNotContain("release/ui");
      }
      if (type == PromptType.MERGE) {
        assertThat(rendered.text()).contains("`refs/remotes/origin/integration/ui`", sourceCommit)
            .doesNotContain("deploymentBranch");
      }
      if (type == PromptType.MERGE || type == PromptType.MERGE_RESUME
          || type == PromptType.REVERT || type == PromptType.REVERT_RESUME) {
        assertThat(rendered.text()).contains(targetCommit, "origin/integration/ui", "Canai")
            .doesNotContain("git fetch", "Fail on fetch error");
      }
      if (type == PromptType.RELEASE_CANDIDATE) {
        assertThat(rendered.text()).contains(sourceCommit, "qa/stable", "deploy/main",
            fields.tagName(), "-source").doesNotContain("release/ui");
        assertThat(rendered.validateReply("""
            {"outcome":"released","summary":"Tagged both commits.",
             "sourceCommit":"%s","targetCommit":"%s"}
            """.formatted(sourceCommit, sourceCommit)))
            .isInstanceOf(PromptReply.ReleaseCandidate.class);
      }
      if (type != PromptType.TICKET_REWRITE && type != PromptType.CATEGORY_CHECK
          && type != PromptType.TICKET_CLASSIFICATION && type != PromptType.CATEGORY_DISCOVERY
          && type != PromptType.INSTRUCTION_DRAFT && type != PromptType.DREAM_UPDATE
          && type != PromptType.INVESTIGATION && type != PromptType.INVESTIGATION_INTERVIEW
          && type != PromptType.INVESTIGATION_TO_TICKETS
          && type != PromptType.ADVICE && type != PromptType.CANCEL && type != PromptType.REPAIR
          && type != PromptType.CODE_HEALTH && type != PromptType.KNOWLEDGE_AUDIT
          && type != PromptType.PRODUCT_DISCOVERY
          && type != PromptType.FACT_REWRITE && type != PromptType.FACT_SPLIT
          && type != PromptType.SUMMARY_REWRITE
          && type != PromptType.DREAMING) {
        assertThat(rendered.validateReply("""
            {"outcome":"needs_input","questions":["A?","B?"],"progress":"Checkpoint"}
            """)).isInstanceOf(PromptReply.Questions.class);
        assertBlockingQuestions(type, input, rendered);
      } else {
        assertThat(text).doesNotContain("## Blocking questions");
        if (type == PromptType.INVESTIGATION_INTERVIEW) {
          assertQuestionGuidance(rendered);
          assertThat(text).contains("up to four per round", "maxItems=4", "starts drafting")
              .doesNotContain("needs_input", "unrecoverable operational blockers");
        }
        assertThatThrownBy(() -> rendered.validateReply(InterviewReplyFixture.REPLY))
            .isInstanceOf(InvalidPromptReplyException.class);
      }
    }
    assertThatThrownBy(() -> prompts.render(PromptType.RELEASE_CANDIDATE, saved))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.prompts().history(yolo.id())).isEmpty();
    store.deletion().delete(yolo.id(), yolo.version(), ignored -> {});
    assertThat(store.prompts().history(maintenance.id())).isEmpty();
    assertThat(store.prompts().history(release.id())).isEmpty();
    assertThat(store.prompts().history(ticket.id())).isEmpty();
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    verify(harness, never()).start(any());
  }

  private void assertBlockingQuestions(PromptType type, PromptInput input,
      RenderedPrompt bundled) throws IOException {
    appTemplates.save(type, "App override");
    final RenderedPrompt app = prompts.render(type, input);
    prompts.templates().save(type, "Board override");
    final RenderedPrompt board = prompts.render(type, input);
    assertThat(app.text()).contains("App override");
    assertThat(board.text()).contains("Board override").doesNotContain("App override");
    assertThat(List.of(bundled, app, board)).allSatisfy(rendered -> {
      assertQuestionGuidance(rendered);
      final String heading = "## Blocking questions\n";
      final String text = rendered.text().replace("\r\n", "\n");
      assertThat(text).containsOnlyOnce(heading);
      final String line = text.split(heading, 2)[1].split("\n\n", 2)[0];
      assertThat(line).doesNotContain("\n").contains("Finish independent work first",
          "needs_input only for unresolved material decisions", "Group questions in order",
          "save resumable context in progress", "failed for unrecoverable operational blockers");
      final PromptReply.Questions reply =
          (PromptReply.Questions) rendered.validateReply(InterviewReplyFixture.REPLY);
      assertThat(reply.questions()).hasSize(3);
      assertThat(reply.questions().get(0).question())
          .contains("Which format?", "**Recommendation** CSV");
      assertThat(reply.questions().get(1).question())
          .contains("Who receives", "**Recommendation** Finance");
      assertThat(reply.questions().get(2).question()).contains("preferred reading density")
          .doesNotContain("Recommendation");
      assertThat(rendered.contract().schema()).isEqualTo(bundled.contract().schema());
    });
    prompts.templates().reset(type);
    assertThat(prompts.render(type, input).text()).isEqualTo(app.text());
    appTemplates.reset(type);
    assertThat(prompts.render(type, input).text()).isEqualTo(bundled.text());
  }

  private static void assertQuestionGuidance(RenderedPrompt rendered) {
    final String description = rendered.contract().description();
    assertThat(description).containsOnlyOnce("one typed object per question")
        .contains("CHOICE (one of 2+ options)", "BOOLEAN (Yes/No)", "RGB (#RRGGBB)",
            "DATE (YYYY-MM-DD)", "INTEGER (whole number)", "TEXT (free text)",
            "distinct trimmed single-line strings", "editable suggestions for TEXT/INTEGER only",
            "exact value string", "must match an option", "justified editable default");
    assertThat(rendered.text().replace(description, ""))
        .contains("Markdown question self-contained and answerable", "context, stakes",
            "trade-offs between meaningful alternatives", "Justify recommendations with evidence",
            "unknown preferences explain effects without recommending",
            "Never recommend skip or Other", "Let the user decide", "Never fill or submit answers")
        .doesNotContain("CHOICE", "INTEGER", "#RRGGBB", "YYYY-MM-DD", "editable suggestions",
            "object per question", "line per option");
  }

  @Test
  void changingInputsKeepsTheSamePrefixWithoutDuplicatingTheCatalog() throws IOException {
    memories.createCategory("StableCategory");
    final RenderedPrompt a = prompts.render(PromptType.CATEGORY_CHECK,
        new PromptInput.Category("Alpha"));
    final RenderedPrompt b = prompts.render(PromptType.CATEGORY_CHECK,
        new PromptInput.Category("Beta"));
    assertThat(a.text()).containsOnlyOnce("StableCategory");
    assertThat(a.text().replace("Alpha", "Beta")).isEqualTo(b.text());
    final TicketDbo ticket = create();
    final String first = prompts.render(PromptType.IMPLEMENTATION,
        new PromptInput.Saved(ticket.id())).text();
    final String next = prompts.render(PromptType.IMPLEMENTATION,
        new PromptInput.Saved(create().id())).text();
    final String resume = prompts.render(PromptType.IMPLEMENTATION_RESUME,
        new PromptInput.Saved(ticket.id())).text();
    assertThat(List.of(first, resume)).allSatisfy(text -> assertThat(text.replaceAll("\\s+", " "))
        .contains("implementation-v17", "proposedProductKnowledge", "lessons", "human review",
            "exactly one `category`", "list_categories",
            "Without source changes (including proposals alone), skip Git and return no_changes.",
            "changes, issues and the scope and result of each check or command",
            "Separate checks covering final content from those run before later edits",
            "Explain those edits, which checks you reran or skipped", "remaining verification gaps",
            "Check for duplicates", "Lessons are advisory",
            "explicit human instructions", "rejected product proposal", "search MCP",
            "entryId", "complete replacement", "empty arrays", "leave catalog edits to Canai",
            "only when the entire entry is obsolete", "intentional requirements change",
            "Code disagreement alone may be a regression", "individual human confirmation",
            "why the conditions that made the advice useful no longer apply")
        .doesNotContain("proposedMemories", "proposedTestableGoals", "addCategories",
            "removeCategories", "skip Git and report", "published revision"));
    assertThat(next).startsWith(first.substring(0, first.indexOf(ticket.id().value())));
    prompts.templates().save(PromptType.DESIGN, "Static $$ cost\n  ${ticket.title}\n## end");
    final RenderedPrompt custom = prompts.render(PromptType.DESIGN,
        new PromptInput.Saved(ticket.id()));
    assertThat(custom.text()).containsSubsequence("Static $ cost", custom.contract().description(),
        "  " + ticket.title(), "## end");
  }

  @Test
  @Tag("native-filesystem")
  void givesDraftsReusableCandidatesAndAllocatesTheFinalIdAtRegistration() throws IOException {
    final TicketDraft fields = new TicketDraft("", "Rough draft", TicketPriority.HIGH, false,
        ENGINE, ENGINE, "layout");
    final PromptInput.Draft draft = prompts.prepareDraft(fields, List.of("Board"), List.of("Goal"));
    final TicketId candidate = draft.ticket().candidateId().orElseThrow();
    assertThat(prompts.prepareDraft(draft.ticket(), draft.categories(), draft.testableGoals()))
        .isEqualTo(draft);
    prompts.templates().save(PromptType.TICKET_REWRITE,
        "${ticket.id}|${ticket.branchName}|${ticket.createdAgo}|${ticket.lastEditedAgo}");
    assertThat(prompts.render(PromptType.TICKET_REWRITE, draft).text())
        .contains("Checking existing goals", "or null", "rewrite-v2")
        .endsWith(candidate + "|canai/" + candidate + "_layout|null|null");
    assertThat(store.tickets().listActive()).isEmpty();
    final TicketDraft named = draft.ticket().toBuilder().title("Registered").build();
    final TicketDbo first = store.register(named, List.of(), List.of(), List.of(), "Editor");
    assertThat(first.id()).isEqualTo(candidate);
    final TicketDbo second = store.register(named, List.of(), List.of(), List.of(), "Editor");
    assertThat(second.id()).isNotEqualTo(candidate);
    assertThat(second.branchName()).isEqualTo("canai/" + second.id() + "_layout");
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.DONE).build());
    final TicketDbo third = store.register(named, List.of(), List.of(), List.of(), "Editor");
    assertThat(third.id()).isNotIn(candidate, second.id());
    assertThat(store.tickets().find(candidate)).get().extracting(TicketDbo::status)
        .isEqualTo(TicketStatus.DONE);
    assertThatThrownBy(() -> prompts.render(PromptType.DESIGN, draft))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @Tag("native-filesystem")
  void archivesOnlyAfterTheClaimedCleanupReturnsACompleteResult() throws IOException {
    final TicketDbo running = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketId id = running.id();
    final TicketInputDbo round = store.input().request(id, running.version(), "Which merge?");
    store.cancellations().request(id, running.version(), round.id(), "Reviewer");
    final TicketCancellationDbo initial = store.cancellations().current(id).orElseThrow();
    open();
    assertThat(store.cancellations().current(id)).contains(initial);
    assertThat(store.input().current(id)).isEmpty();
    assertThat(store.tickets().listActive()).extracting(ticket -> ticket.id()).contains(id);

    final RenderedPrompt prompt = prompts.render(PromptType.CANCEL, new PromptInput.Saved(id));
    final TicketPromptRequestDbo first = store.cancellations().claim(initial, ENGINE, prompt)
        .orElseThrow();
    assertThat(store.prompts().find(id, first.id())).contains(first);
    assertThat(store.cancellations().claim(initial, ENGINE, prompt)).isEmpty();
    assertThatThrownBy(() -> prompt.validateReply("""
        {"outcome":"canceled","summary":"Could not confirm the remote branch."}
        """)).isInstanceOf(InvalidPromptReplyException.class);
    store.cancellations().fail(first, State.INVALID_REPLY, "Could not confirm the remote branch.");
    assertThat(store.tickets().find(id).orElseThrow().status()).isSameAs(TicketStatus.RUNNING);

    store.cancellations().retry(id, store.metadata(id).version(), first.id());
    final TicketCancellationDbo retried = store.cancellations().current(id).orElseThrow();
    final TicketPromptRequestDbo second = store.cancellations().claim(retried, ENGINE, prompt)
        .orElseThrow();
    final String response = """
        {"outcome":"canceled","summary":"Reversed the merge and checked both branch locations.",
         "revertedCommits":[],"localBranch":"deleted","remoteBranch":"absent"}
        """;
    final PromptReply.Cancellation canceled =
        (PromptReply.Cancellation) prompt.validateReply(response);
    assertThatThrownBy(() -> store.cancellations().complete(first, canceled))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> store.cancellations().complete(second, canceled))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.promptResponses().record(new TicketPromptResponseDbo(id, second.id(), true, response,
        second.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    store.cancellations().complete(second, canceled);
    open();
    assertThat(store.tickets().find(id).orElseThrow().status()).isSameAs(TicketStatus.DONE);
    assertThat(store.cancellations().current(id)).get().satisfies(job -> {
      assertThat(job.state()).isEqualTo(State.CANCELED);
      assertThat(job.explanation()).isEqualTo(canceled.summary());
    });
  }

  @Test
  void categoryChecksAcceptOnlyTheCatalogSuppliedToThatRequest() throws IOException {
    final PromptInput.Category category = new PromptInput.Category("Layouts");
    memories.createCategory("Layout");
    prompts.templates().save(PromptType.CATEGORY_CHECK, "${categoryText}\n${allCategories}");
    final RenderedPrompt first = prompts.render(PromptType.CATEGORY_CHECK, category);
    assertThat(first.text()).contains("Layouts\nallCategories:", "Layout");
    memories.createCategory("Layouts");
    final String match = "{\"existingCategory\":\"Layouts\"}";
    assertThatThrownBy(() -> first.validateReply(match))
        .isInstanceOf(InvalidPromptReplyException.class);
    assertThat(prompts.render(PromptType.CATEGORY_CHECK, category).validateReply(match))
        .isEqualTo(new PromptReply.Category(Optional.of("Layouts")));
    assertThatThrownBy(() -> prompts.render(PromptType.IMPLEMENTATION, category))
        .isInstanceOf(IllegalArgumentException.class);
  }
}

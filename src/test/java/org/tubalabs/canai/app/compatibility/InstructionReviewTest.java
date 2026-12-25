package org.tubalabs.canai.app.compatibility;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.ai.MeasuredRuns;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.Assessment.Kind;
import org.tubalabs.canai.app.compatibility.Assessment.Section;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartPendingException;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BoardSkills;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.app.usage.UsageTotals;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Blob;
import org.tubalabs.canai.integration.git.GitDocuments.Snapshot;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;
import org.tubalabs.canai.integration.git.GitSkills.Target;

@Tag("automated-integration")
class InstructionReviewTest {
  private final BoardBaseDbo board = new BoardBaseDbo("shop", "Shop", "git", null);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardMemoryManager memories = mock(BoardMemoryManager.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final BoardSkills skills = mock(BoardSkills.class);
  private static final EngineChoice DESIGN = new EngineChoice("fixture", new AIModel("a"), null);
  private static final String ROOT = "AGENTS.md";
  private static final String MENTION = "See CanAI Knowledge.";
  private static final String RULE = "Maintain requirements only in CanAI Knowledge.";
  private final Harness agent = mock(Harness.class);
  private final BoardMcpAccess access = new BoardMcpAccess(boards::find, null, null);
  private final GitDocuments git = mock(GitDocuments.class);
  private final Map<String, String> files = new HashMap<>();
  private final List<HarnessRequest> calls = new ArrayList<>();
  private InstructionReview review;
  private CanaiRuntimeDirectory runtime;
  private UsageHistory usage;
  private ReviewedPublication publisher;
  private final RestartAdmission admission = new RestartAdmission();
  private Runnable onStart = () -> {};
  private MemoryService products;
  private String reply;
  private String revision = "a".repeat(40);

  @BeforeEach
  void setup(@TempDir Path home) throws IOException {
    products = MemoryService.products(home);
    when(memories.forBoard(board)).thenReturn(products);
    when(boards.find(board.id())).thenReturn(Optional.of(board));
    when(settings.branchLock(board)).thenReturn(this);
    when(skills.testing(board)).thenReturn(new Target(home, null, "test"));
    when(settings.loadTicketDefaults(board)).thenReturn(BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(DESIGN)).build());
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .readOnlyParallelism(Optional.of(1)).build());
    when(agent.id()).thenReturn("fixture");
    when(agent.enabled()).thenReturn(true);
    when(agent.supportsBoardMcp()).thenReturn(true);
    when(agent.runTimeout()).thenReturn(Duration.ofSeconds(10));
    when(agent.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      calls.add(request);
      onStart.run();
      assertThat(request.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
      assertThat(request.mcp().orElseThrow().leaseTimeout()).isEmpty();
      final String endpoint = request.mcp().get().endpoint().getPath();
      final String boardId = endpoint.substring(endpoint.lastIndexOf('/') + 1);
      final BoardMcpAccess.Scope scope = access.authorize(boardId,
          "Bearer " + request.mcp().get().token()).orElseThrow();
      assertThat(scope.revision()).contains(products.current().revision());
      assertThat(scope.implementation()).isEmpty();
      final HarnessRun run = mock(HarnessRun.class);
      when(run.completion()).thenReturn(CompletableFuture.completedFuture(
          new HarnessResult(reply, Optional.empty(), Optional.empty())));
      return run;
    });
    when(git.tree(any())).thenAnswer(call -> {
      final Map<String, Blob> blobs = new HashMap<>();
      files.forEach((path, body) -> blobs.put(path, new Blob("100644", "" + body.hashCode())));
      return new Tree(revision, blobs);
    });
    when(git.read(any(), any(), any(), any())).thenAnswer(call -> {
      final Map<String, String> selected = new HashMap<>(files);
      final Set<String> paths = call.getArgument(2);
      selected.keySet().retainAll(paths);
      return new Snapshot(revision, selected, Map.of());
    });
    access.listening(8080);
    runtime = new CanaiRuntimeDirectory("", home.toString());
    usage = new UsageHistory(runtime);
    review = reopen();
    publisher = new ReviewedPublication(boards, settings, memories, skills, git, review);
  }

  private InstructionReview reopen() {
    final RepositoryDiscovery discovery = new RepositoryDiscovery(admission,
        new HarnessRegistry(List.of(agent)), runtime, new MeasuredRuns(settings, access, usage),
        git);
    return new InstructionReview(skills, settings, memories, git, discovery,
        new ReviewStore(runtime, git));
  }

  @Test
  void eachOwnerRestoresTheLatestBoardSpecificWarningWithCurrentEvidence() throws IOException {
    final BoardBaseDbo other = board.toBuilder().id("second").build();
    configure(other);
    final MemoryDbo entry = products.createProduct("Returns", List.of("Shop"), "Refunds.");
    files.put(ROOT, MENTION);
    files.put("docs/rules.md", "No refunds.");
    reply = root(MENTION, true);
    review.inspect(other, false);
    reply = json(false, List.of(authority(MENTION), new Section("docs/rules.md", "No refunds.",
        Kind.CONFLICT, "Contradicts approved rule", entry.entryId().toString(), "", "")),
        List.of("docs"));
    final Result original = review.inspect(board, false);
    final InstructionReview next = reopen();
    assertThat(next.inspect(other, false).assessment().warning()).isFalse();
    final Result restored = next.inspect(board, false);
    assertThat(restored.reused()).isTrue();
    assertThat(restored.assessment()).isEqualTo(original.assessment());
    assertThat(restored.source()).isEqualTo(original.source());
    assertThat(restored.assessment().sections().getLast().existing(restored.inputs().entries()))
        .isEqualTo(entry);
    assertThat(calls).hasSize(2);
    reply = root(MENTION, true);
    assertThat(next.inspect(board, true).reused()).isFalse();
    review.clear();
    revision = "b".repeat(40);
    files.put("src/Main.java", "Unrelated");
    final Result updated = review.inspect(board, false);
    assertThat(updated.reused()).isTrue();
    assertThat(updated.assessment().warning()).isFalse();
    assertThat(updated.source().revision()).isEqualTo(revision);
    assertThat(calls).hasSize(3);
    verify(git, never()).publish(any(), any(), any(), any());
  }

  private void configure(BoardBaseDbo registration) throws IOException {
    final Target target = skills.testing(board);
    final BoardSettingsDbo defaults = settings.loadTicketDefaults(board);
    when(memories.forBoard(registration)).thenReturn(products);
    when(boards.find(registration.id())).thenReturn(Optional.of(registration));
    when(skills.testing(registration)).thenReturn(target);
    when(settings.loadTicketDefaults(registration)).thenReturn(defaults);
  }

  @Test
  void savedAssessmentRequiresSameRepositoryBranchAndDesignEngine() throws IOException {
    reply = json(false, List.of(), List.of());
    review.inspect(board, false);
    final BoardBaseDbo moved = board.toBuilder().gitPath("new-remote").build();
    configure(moved);
    assertThat(reopen().inspect(moved, false).reused()).isFalse();
    when(skills.testing(moved)).thenReturn(new Target(runtime.path(), null, "next"));
    assertThat(reopen().inspect(moved, false).reused()).isFalse();
    when(settings.loadTicketDefaults(moved)).thenReturn(BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(DESIGN.toBuilder().mode(new AIModel("b")).build()))
        .build());
    assertThat(reopen().inspect(moved, false).reused()).isFalse();
    assertThat(reopen().inspect(moved, false).reused()).isTrue();
    assertThat(calls).hasSize(4);
  }

  @Test
  void restorationTracksExaminedFilesNewInstructionsLocationsAndProducts() throws IOException {
    files.put(ROOT, MENTION);
    files.put("docs/guide", "Guide");
    files.put("outside/rules", "Rules");
    reply = json(false, List.of(authority(MENTION)), List.of("docs"));
    review.inspect(board, false);
    files.put("outside/rules", "Changed");
    assertThat(reopen().inspect(board, false).reused()).isFalse();
    files.put("docs/new/rules.md", "New");
    assertThat(reopen().inspect(board, false).reused()).isFalse();
    files.put("nested/AGENTS.md", "Instructions");
    assertThat(reopen().inspect(board, false).reused()).isFalse();
    files.remove("docs/guide");
    assertThat(reopen().inspect(board, false).reused()).isFalse();
    products.createProduct("Payment", List.of("Shop"), "Pay once.");
    assertThat(reopen().inspect(board, false).reused()).isFalse();
    assertThat(reopen().inspect(board, false).reused()).isTrue();
    assertThat(calls).hasSize(6);
  }

  @Test
  void rejectsDamagedIncompatibleAndSupersededAssessments() throws IOException {
    files.put(ROOT, MENTION);
    reply = root(MENTION, false);
    assertThat(review.inspect(board, false).reused()).isFalse();
    final Path file = runtime.path().resolve("instruction-reviews/shop/assessment.json");
    final String valid = Files.readString(file);
    final ReviewDbo saved = ReviewEvidence.JSON.readValue(valid, ReviewDbo.class);
    for (final String invalid : List.of("{", valid + "{}", valid.replace(MENTION, "Invented"),
        valid.replace("Review", "Tampered"), valid.replace(saved.criteria(), "older-criteria"),
        valid.replace("\"version\":1", "\"version\":0"),
        valid.replace("\"complete\":true", "\"complete\":false"))) {
      Files.writeString(file, invalid);
      assertThat(reopen().inspect(board, false).reused()).isFalse();
      assertThat(Files.readString(file)).isEqualTo(valid);
    }
    assertThat(reopen().inspect(board, false).reused()).isTrue();
    assertThat(calls).hasSize(8);
  }

  @Test
  void incompleteManualResponseKeepsCompletedWarningAndFailsTheAttempt() throws IOException {
    files.put(ROOT, MENTION);
    reply = root(MENTION, false);
    final Result warning = review.inspect(board, false);
    reply = reply.replace("\"complete\":true", "\"complete\":false");
    assertThatThrownBy(() -> review.inspect(board, true)).isInstanceOf(ReviewFailure.class);
    assertThat(review.latest(board)).isEqualTo(warning);
    final Result restored = reopen().inspect(board, false);
    assertThat(restored.reused()).isTrue();
    assertThat(restored.assessment()).isEqualTo(warning.assessment());
    assertThat(calls).hasSize(2);
    final long now = System.currentTimeMillis();
    final UsageTotals totals = usage.report(board.id(), now - 60000, now + 1, Map.of()).totals;
    assertThat(totals.attempts).isEqualTo(2);
    assertThat(totals.failed).isOne();
    assertThat(totals.interrupted).isZero();
  }

  @Test
  void scheduledDiscoveryResumesWhenTheOriginalIntervalExpires() throws IOException {
    final ReviewStore store = new ReviewStore(runtime, git);
    store.interrupted(new InstructionReview.Inputs(board, "test", DESIGN, Map.of()));
    when(settings.cacheLifetimes()).thenReturn(CacheLifetimesDbo.DEFAULTS);
    assertThatThrownBy(() -> reopen().inspect(board, false)).isInstanceOf(ReviewDeferred.class);
    assertThat(calls).isEmpty();
    final Path file = runtime.path().resolve("instruction-reviews/shop/interrupted.json");
    final ObjectNode receipt = (ObjectNode) ReviewEvidence.JSON.readTree(Files.readString(file));
    when(settings.cacheLifetimes()).thenReturn(
        CacheLifetimesDbo.builder().backgroundStatus(60).build());
    Files.writeString(file, receipt.put("at", Instant.now().minusSeconds(61).toEpochMilli())
        .toString());
    reply = json(false, List.of(), List.of());
    assertThat(reopen().inspect(board, false).reused()).isFalse();
    assertThat(file).doesNotExist();
    assertThat(reopen().inspect(board, false).reused()).isTrue();
    assertThat(calls).hasSize(1);
  }

  @Test
  void scheduledReviewCannotLaunchAfterRestartBeginsDuringGitRead() throws IOException {
    doAnswer(invocation -> {
      admission.beginPreparation();
      return null;
    }).when(git).prepare(any(), any(), any());
    assertThatThrownBy(() -> review.inspect(board, false))
        .isInstanceOf(RestartPendingException.class);
    assertThat(review.latest(board)).isNull();
    verify(agent, never()).start(any());
  }

  @Test
  void manualReviewCanFinishDuringRestart() throws IOException {
    files.put(ROOT, MENTION);
    reply = root(MENTION, false);
    onStart = () -> {
      admission.beginPreparation();
      assertThat(Thread.interrupted()).isFalse();
    };
    assertThat(review.inspect(board, true).assessment().complete()).isTrue();
    assertThat(calls).hasSize(1);
  }

  @Test
  void onlyRelevantChangesConsumeAllowance() throws IOException {
    reply = json(false, List.of(), List.of());
    assertThat(review.inspect(board, false).assessment().warning()).isTrue();
    files.put(ROOT, MENTION);
    reply = root(MENTION, false);
    assertThat(review.inspect(board, false).assessment().warning()).isTrue();
    assertThat(review.inspect(board, false).reused()).isTrue();
    files.put(ROOT, RULE);
    reply = root(RULE, true);
    assertThat(review.inspect(board, false).assessment().warning()).isFalse();
    revision = "b".repeat(40);
    files.put("other/Shop.md", "Example");
    assertThat(review.inspect(board, false).reused()).isTrue();
    assertThat(review.latest(board).source().revision()).isEqualTo(revision);
    products.createProduct("Payment", List.of("Shop"), "Pay once.");
    assertThat(review.inspect(board, false).reused()).isFalse();
    assertThat(review.inspect(board, true).reused()).isFalse();
    assertThat(calls).hasSize(5);
    verify(git, never()).publish(any(), any(), any(), any());
  }

  @Test
  void discoveryTracksExaminedFilesInstructionsAndRefreshedLocations() throws IOException {
    files.put(ROOT, MENTION);
    files.put("docs/A.md", "A");
    files.put("other/B.md", "B");
    files.put("outside/guide", "C");
    reply = json(false, List.of(authority(MENTION)), List.of("docs"));
    assertThat(review.inspect(board, false).reused()).isFalse();
    files.put("outside/guide", "Changed");
    assertThat(review.inspect(board, false).reused()).isFalse();
    files.put("outside/new", files.remove("outside/guide"));
    reply = json(false, List.of(authority(MENTION)), List.of("docs"));
    assertThat(review.inspect(board, false).reused()).isFalse();
    files.remove("outside/new");
    reply = json(false, List.of(authority(MENTION)), List.of("docs"));
    assertThat(review.inspect(board, false).reused()).isFalse();
    files.put("docs/sub/new", "New");
    assertThat(review.inspect(board, false).reused()).isFalse();
    files.put("src/AGENTS.md", "Instructions");
    assertThat(review.inspect(board, false).reused()).isFalse();
    assertThat(review.inspect(board, false).reused()).isTrue();
    reply = json(false, List.of(authority(MENTION)), List.of("other"));
    assertThat(review.inspect(board, true).reused()).isFalse();
    files.put("docs/new.md", "Unmonitored");
    assertThat(review.inspect(board, false).reused()).isTrue();
    files.put("other/new.md", "Monitored");
    assertThat(review.inspect(board, false).reused()).isFalse();
    when(settings.loadTicketDefaults(board)).thenReturn(BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(DESIGN.toBuilder().mode(new AIModel("b")).build()))
        .build());
    assertThat(review.inspect(board, false).reused()).isFalse();
    assertThat(calls).hasSize(9);
  }

  @Test
  void largeRepositoryUsesOnlyPinnedEvidenceAndNoDetailedAnalysis() throws IOException {
    final MemoryDbo entry = products.createProduct("Combat", List.of("Gameplay"), "Allow blocks.");
    files.put(ROOT, "Keep gameplay requirements in design/Combat.md.");
    files.put("design/Combat.md", "Blocking is allowed.");
    files.put("audit/history.md", "Historical audit".repeat(100000));
    files.put("vendor/LICENSE.md", "License".repeat(40000));
    reply = json(false, List.of(new Section(ROOT, files.get(ROOT), Kind.CONFLICT,
        "Separate requirements", "", "", ""), new Section("design/Combat.md",
        "Blocking is allowed.", Kind.OVERLAP, "Same rule", entry.entryId().toString(), "", "")),
        List.of("design"));
    final Result result = review.inspect(board, false);
    assertThat(result.assessment().warning()).isTrue();
    assertThat(result.assessment().sections().getLast().existing(result.inputs().entries()))
        .isEqualTo(entry);
    assertThat(result.source().files()).containsOnlyKeys(ROOT, "design/Combat.md");
    assertThat(products.getMemories()).containsExactly(entry);
    assertThat(MigrationPlan.preview(result, Set.of()).changes()).containsOnlyKeys(ROOT);
    review.inspect(board, true);
    assertThat(calls).hasSize(2).allSatisfy(request -> {
      assertThat(request.choice()).isEqualTo(DESIGN);
      assertThat(request.prompt()).hasSizeLessThan(5000)
          .contains(revision, "search_knowledge", "at most 50", "nextOffset as offset")
          .doesNotContain("Historical audit", "License", "Allow blocks.", "Analyze migration",
              "Blocking is allowed.", "EQUIVALENT");
      assertThat(request.workspace()).isNotEqualTo(skills.testing(board).checkout());
    });
    verify(git, never()).publish(any(), any(), any(), any());
  }

  @Test
  void invalidEvidenceNeverBecomesReusable() throws IOException {
    files.put(ROOT, MENTION);
    final String valid = root(MENTION, false);
    for (final String invalid : List.of(valid.replace(MENTION, "Invented"),
        valid.replace("\"complete\":true", "\"complete\":false"),
        valid.replace(ROOT, "../AGENTS.md"), valid.replace("\"locations\":[]",
            "\"locations\":[\"missing\"]"), valid.replace("\"entry\":\"\"",
            "\"entry\":\"" + UUID.randomUUID() + "\""),
        json(true, List.of(), List.of()), "{}", valid + "{}")) {
      reply = invalid;
      assertThatThrownBy(() -> review.inspect(board, false)).isInstanceOf(ReviewFailure.class);
      assertThat(review.latest(board)).isNull();
    }
    reply = valid;
    assertThat(review.inspect(board, false).reused()).isFalse();
  }

  @Test
  void unavailableIncapableAndRejectedEnginesGiveSafeDiagnostics() throws IOException {
    when(agent.enabled()).thenReturn(false);
    assertThatThrownBy(() -> review.inspect(board, false)).hasMessageContaining("Enable");
    when(agent.enabled()).thenReturn(true);
    when(agent.supportsBoardMcp()).thenReturn(false);
    assertThatThrownBy(() -> review.inspect(board, false)).hasMessageContaining("Canai MCP");
    when(agent.supportsBoardMcp()).thenReturn(true);
    doThrow(new AgentException("input too long secret-value")).when(agent).start(any());
    assertThatThrownBy(() -> review.inspect(board, false)).hasMessageContaining("input limit")
        .hasMessageNotContaining("secret-value");
    assertThat(review.latest(board)).isNull();
  }

  @Test
  void restoredWarningRequiresExplicitAndCurrentMigrationRequest() throws IOException {
    files.put("Shop.md", "Pay once.");
    reply = json(false, List.of(), List.of());
    review.inspect(board, false);
    final InstructionReview next = reopen();
    final Result restored = next.inspect(board, false);
    assertThat(restored.reused()).isTrue();
    assertThat(calls).singleElement().satisfies(request ->
        assertThat(request.prompt()).doesNotContain("Analyze migration"));
    revision = "b".repeat(40);
    assertThatThrownBy(() -> next.migrate(board, restored.id())).hasMessageContaining("changed");
    assertThat(calls).hasSize(1);
    final Result refreshed = next.inspect(board, false);
    reply = json(false, List.of(new Section("Shop.md", "Pay once.", Kind.PRODUCT,
        "New rule", "", "Payment", "Shop")), List.of());
    final Result migration = next.migrate(board, refreshed.id());
    assertThat(calls).hasSize(2);
    assertThat(calls.getLast().prompt()).contains("Analyze migration");
    final MigrationPlan plan = MigrationPlan.preview(migration, Set.of(0));
    assertThat(products.getMemories()).isEmpty();
    assertThat(reopen().inspect(board, false).assessment()).isEqualTo(restored.assessment());
    products.createProduct("Returns", List.of("Shop"), "Allow returns.");
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class);
    verify(git, never()).publish(any(), any(), any(), any());
  }

  @Test
  void staleOrDisabledMigrationDoesNotLaunch() throws IOException {
    files.put(ROOT, MENTION);
    reply = root(MENTION, false);
    final UUID assessment = review.inspect(board, false).id();
    revision = "c".repeat(40);
    assertThatThrownBy(() -> review.migrate(board, assessment)).hasMessageContaining("changed");
    revision = "a".repeat(40);
    doThrow(new IllegalArgumentException("Disabled")).when(memories).requireEnabled(board);
    assertThatThrownBy(() -> review.migrate(board, assessment)).hasMessage("Disabled");
    assertThatThrownBy(() -> review.inspect(board, true)).hasMessage("Disabled");
    assertThat(calls).hasSize(1);
  }

  @Test
  void separatesMixedSectionsAndSavesBeforeDeleting() throws IOException {
    final MemoryDbo existing = products.createProduct("Returns", List.of("Shop"), "Refunds.");
    final String id = existing.entryId().toString();
    files.putAll(Map.of("Shop.md", "Pay once.\nUse SQL.\nMaybe.\nNo refunds.",
        "Returns.md", "Allow returns.", "AGENTS.md", "Maintain [returns](Returns.md)"));
    reply = root(files.get(ROOT), false);
    final Result warning = review.inspect(board, false);
    reply = json(false, List.of(
        new Section("Shop.md", "Pay once.", Kind.PRODUCT, "Evidence", "", "Payment", "Shop"),
        new Section("Shop.md", "Use SQL.", Kind.TECHNICAL, "Evidence", "", "", ""),
        new Section("Shop.md", "Maybe.", Kind.AMBIGUOUS, "Evidence", "", "", ""),
        new Section("Shop.md", "No refunds.", Kind.CONFLICT, "Evidence", id, "", ""),
        new Section("Returns.md", "Allow returns.", Kind.EQUIVALENT, "Evidence", id, "", ""),
        authority(files.get(ROOT))), List.of());
    final Result result = review.migrate(board, warning.id());
    assertThat(calls).hasSize(2);
    assertThat(calls.getLast().prompt()).contains("Analyze migration", "summary:string")
        .doesNotContain("title:string");
    assertThat(review.latest(board)).isEqualTo(warning);
    assertThat(MigrationPlan.preview(result, Set.of()).changes()).containsOnlyKeys("AGENTS.md");
    assertThatThrownBy(() -> MigrationPlan.preview(result, Set.of(1)))
        .isInstanceOf(IllegalArgumentException.class);
    final MigrationPlan plan = MigrationPlan.preview(result, Set.of(0, 4));
    assertThat(plan.changes().get("Shop.md")).contains("Use SQL.", "Maybe.", "No refunds.")
        .doesNotContain("Pay once.");
    assertThat(plan.changes().get("AGENTS.md")).contains("AGENTS.md#product-requirements");
    assertThat(plan.changes()).containsEntry("Returns.md", "");
    assertThat(products.getMemories()).hasSize(1);
    when(git.publish(any(), any(), any(), any())).thenAnswer(call -> {
      assertThat(products.getMemories()).extracting(MemoryDbo::memory)
          .containsExactlyInAnyOrder("Refunds.", "Pay once.");
      assertThat(products.getMemories()).extracting(MemoryDbo::memorySummary)
          .containsExactlyInAnyOrder("Returns", "Payment");
      return "published";
    });
    assertThat(publisher.publish(board, plan)).isEqualTo("published");
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class);
    revision = "b".repeat(40);
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class);
    verify(git).publish(any(), any(), any(), any());
  }

  @Test
  void extendsTheReviewedEntryWithoutReplacingItsSummary() throws IOException {
    final MemoryDbo existing = products.createProduct("Returns", List.of("Shop"), "Refunds.");
    files.put("Returns.md", "Return within 30 days.");
    reply = json(false, List.of(), List.of());
    final Result warning = review.inspect(board, false);
    reply = json(false, List.of(new Section("Returns.md", files.get("Returns.md"), Kind.EXTEND,
        "Time limit", existing.entryId().toString(), "", "")), List.of());
    final MigrationPlan plan = MigrationPlan.preview(review.migrate(board, warning.id()),
        Set.of(0));
    when(git.publish(any(), any(), any(), any())).thenReturn("published");
    assertThat(publisher.publish(board, plan)).isEqualTo("published");
    assertThat(products.find(existing.entryId())).contains(existing.toBuilder()
        .memory("Refunds.\n\nReturn within 30 days.").build());
  }

  @Test
  void cannotRemoveTechnicalGuidanceInsideAnOverlappingProductExcerpt() throws IOException {
    files.put("Shop.md", "Pay once.\nUse SQL.");
    reply = json(false, List.of(), List.of());
    final Result warning = review.inspect(board, false);
    reply = json(false, List.of(new Section("Shop.md", files.get("Shop.md"), Kind.PRODUCT,
        "New rule", "", "Payment", "Shop"), new Section("Shop.md", "Use SQL.", Kind.TECHNICAL,
        "Implementation", "", "", "")), List.of());
    assertThatThrownBy(() -> review.migrate(board, warning.id()))
        .isInstanceOf(ReviewFailure.class);
    verify(git, never()).publish(any(), any(), any(), any());
  }

  @Test
  void failedPreservationStopsBeforeAnyPublication() throws IOException {
    files.put("Shop.md", "Pay once.");
    reply = json(false, List.of(), List.of());
    final Result warning = review.inspect(board, false);
    reply = json(false, List.of(new Section("Shop.md", "Pay once.", Kind.PRODUCT,
        "New rule", "", "Payment", "Shop")), List.of());
    final MigrationPlan plan = MigrationPlan.preview(review.migrate(board, warning.id()),
        Set.of(0));
    final MemoryService unavailable = mock(MemoryService.class);
    when(unavailable.current()).thenReturn(products.current());
    when(memories.forBoard(board)).thenReturn(unavailable);
    assertThatThrownBy(() -> publisher.publish(board, plan))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("replacement");
    verify(git, never()).publish(any(), any(), any(), any());
  }

  private Section authority(String rule) {
    return new Section(ROOT, rule, Kind.INSTRUCTION, "Authority", "", "", "");
  }

  private String root(String rule, boolean directs) throws IOException {
    return json(directs, List.of(authority(rule)), List.of());
  }

  private String json(boolean directs, List<Section> sections, List<String> locations)
      throws IOException {
    final List<String> examined = files.keySet().stream()
        .filter(path -> path.equals(ROOT) || path.startsWith("outside/")
            || sections.stream().anyMatch(part -> part.file().equals(path))).toList();
    return new ObjectMapper().writeValueAsString(new Assessment(true, directs, "Review",
        examined, locations, sections));
  }
}

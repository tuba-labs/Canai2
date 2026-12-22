package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.report.DreamLog;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.DreamCatalog;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.git.DreamEvidence;

@Tag("automated-integration")
class DreamWorkflowTest {
  private static final Instant NOW = Instant.parse("2026-12-20T02:00:00Z");
  private static final String TESTING = "a".repeat(40);
  private static final String HISTORY = "b".repeat(40);
  private static final String FIRST = "CA-261218-ABC234";
  private static final List<String> CATEGORIES = List.of("Workflow");
  private final DreamEvidence git = mock(DreamEvidence.class);
  private final DreamPlanner planner = new DreamPlanner(git);
  private final DreamProposals proposals = new DreamProposals(git);
  @TempDir
  Path root;
  private Path board;
  private Path log;
  private DreamJournal journal;
  private MemoryService products;
  private LessonService lessons;
  private DreamCatalog catalog;
  private DreamDecisions decisions;

  @BeforeEach
  void open() throws IOException {
    board = root.resolve("board");
    Files.createDirectories(board);
    log = root.resolve("history");
    journal = new DreamJournal(log);
    products = MemoryService.products(board);
    lessons = new LessonService(board, products);
    catalog = new DreamCatalog(products, lessons);
    decisions = new DreamDecisions(journal, catalog, new DreamLog(log));
    when(git.head(board)).thenReturn(HISTORY);
    when(git.archives(board, "", HISTORY)).thenReturn(List.of(FIRST, "CA-261219-ABC235"));
  }

  @Test
  void learnsAcrossTicketsWithoutIndividualProposalsAndRecoversAfterCatalogWrite()
      throws IOException {
    final DreamScope scope = plan();
    final Dream reply = (Dream) new PromptContracts()
        .forRequest(ReplyKind.DREAMING, List.of(), List.of()).validate("""
            {"examined":"Two corrections","checked":[],"generality":{},
            "tickets":["CA-261218-ABC234","CA-261219-ABC235"],
            "findings":[{"action":"CREATE","kind":"LESSON","summary":"Keep filters",
            "category":"Workflow","content":"Check active filters after refresh.",
            "citation":"CA-261218-ABC234","evidence":"Both testers lost selections.",
            "reason":"Prevent recurring resets."}]}
            """);
    final DreamRunDbo run = record(scope, reply);
    final DreamReviewDbo intent = first(run).toBuilder().state(State.AUTOMATING)
        .decided(Optional.of(NOW)).build();
    catalog.apply(intent.finding(), intent.id(), "", "", false, () -> journal.save(intent));
    assertThat(journal.complete(run.id())).isFalse();
    open();
    decisions.finish(run, true);
    assertThat(first(run).state()).isEqualTo(State.AUTOMATIC);
    journal.save(intent.transition(State.LOGGING));
    open();
    decisions.finish(run, false);
    assertThat(lessons.display()).singleElement().satisfies(item ->
        assertThat(item.entryId()).isEqualTo(intent.id()));
    assertThat(journal.complete(run.id())).isTrue();
    assertThat(first(run).state()).isEqualTo(State.AUTOMATIC);
    assertThat(log.resolve("dream-posts")).isDirectoryContaining("glob:**.yml");
    assertThat(proposals.validate(scope, reply, journal)).isEmpty();
  }

  @Test
  void keepsRemovalsAndRegressionsProtectedAndRejectsStaleDecisions() throws IOException {
    final MemoryDbo keep = product("Keep filters");
    final MemoryDbo remove = product("Old");
    final MemoryDbo stale = product("Edit");
    final MemoryDbo reject = product("Reject");
    final DreamScope scope = plan();
    final DreamRunDbo run = record(scope, reply(scope,
        finding(Action.REGRESSION, keep), finding(Action.REMOVE, remove),
        finding(Action.REMOVE, stale), finding(Action.REMOVE, reject)));
    decisions.finish(run, true);
    assertThat(products.getMemories()).hasSize(4);
    assertThat(item(run, keep).state()).isEqualTo(State.REGRESSION);
    assertThatThrownBy(() -> decisions.decide(item(run, keep), true))
        .isInstanceOf(IllegalStateException.class);
    decisions.decide(item(run, reject), false);
    products.rename(stale.entryId(), "Human edit");
    decisions.decide(item(run, stale), true, Optional.of("Stale"));
    decisions.decide(item(run, remove), true);
    open();
    assertThat(log.resolve("dream-posts")).doesNotExist();
    assertThat(item(run, reject).state()).isEqualTo(State.REJECTED);
    assertThat(item(run, stale).state()).isEqualTo(State.STALE);
    assertThat(item(run, remove).previous()).contains("Old");
    assertThat(products.find(remove.entryId())).isEmpty();
    assertThat(products.find(stale.entryId()).orElseThrow().title()).isEqualTo("Human edit");
    assertThat(products.getMemories()).hasSize(3);
  }

  @Test
  void restoresOnlyApprovedWordingAcrossCatalogAndLogInterruptions() throws IOException {
    final MemoryDbo remove = product("Private entry");
    final DreamScope scope = plan();
    final DreamRunDbo run = record(scope, reply(scope, finding(Action.REMOVE, remove)));
    decisions.finish(run, false);
    final DreamReviewDbo pending = first(run);
    final Optional<String> wording = Optional.of("Retired an outdated filter rule.");
    final DreamDecisions disabled = new DreamDecisions(journal, catalog, new DreamLog(log, false));
    assertThatThrownBy(() -> disabled.decide(pending, true, wording))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> decisions.decide(pending, true, Optional.of("  ")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(first(run).state()).isEqualTo(State.PENDING);
    final DreamReviewDbo intent = pending.toBuilder().state(State.APPROVING)
        .decided(Optional.of(NOW)).publicSummary(wording).build();
    catalog.apply(intent.finding(), intent.id(), intent.expected(), "", false,
        () -> journal.save(intent));
    open();
    new DreamDecisions(journal, catalog, new DreamLog(log, false)).finish(run, false);
    assertThat(first(run).state()).isEqualTo(State.ACCEPTED);
    final Path post = log.resolve("dream-posts").resolve(intent.id() + ".yml");
    assertThat(post).content().contains(wording.get(), "REMOVE", "PRODUCT")
        .doesNotContain("Private entry", FIRST, "Reviewed tests", "Decision");
    final String original = Files.readString(post);
    journal.save(intent.transition(State.LOGGING));
    open();
    decisions.finish(run, false);
    assertThat(first(run).publicSummary()).isEqualTo(wording);
    assertThat(post).content().isEqualTo(original);
    assertThatThrownBy(() -> decisions.decide(first(run), true, wording))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void requiresBothConsolidationRevisionsAndKeepsPriorText() throws IOException {
    final LessonDbo first = lessons.create("First", "Same", CATEGORIES, Optional.empty());
    final LessonDbo second = lessons.create("Second", "Same", CATEGORIES, Optional.empty());
    final DreamScope scope = plan();
    final DreamFinding consolidate = new DreamFinding(Action.CONSOLIDATE, Kind.LESSON,
        Optional.of(first.entryId()), Optional.of(second.entryId()), "Duplicate", "", "", FIRST,
        "Identical text", "Avoid repetition");
    final DreamRunDbo run = record(scope, reply(scope, consolidate));
    decisions.finish(run, false);
    assertThat(lessons.display()).hasSize(2);
    lessons.update(second.entryId(), "Second", "New text", CATEGORIES);
    decisions.decide(first(run), true);
    assertThat(first(run).state()).isEqualTo(State.STALE);
    assertThat(first(run).previous()).contains("Same");
    assertThat(lessons.display()).hasSize(2);
  }

  @Test
  void validatesEvidenceAndCompleteCoverageBeforeAdvancingTheCheckpoint() throws IOException {
    final MemoryDbo current = product("Initial");
    final DreamScope scope = plan();
    assertThatThrownBy(() -> record(scope, new Dream("Skipped", List.of(), List.of(), List.of())))
        .isInstanceOf(IllegalArgumentException.class);
    final DreamFinding invalid = new DreamFinding(Action.REMOVE, Kind.PRODUCT,
        Optional.of(current.entryId()), Optional.empty(), "Unknown", "", "", "missing",
        "Unknown", "Obsolete");
    assertThatThrownBy(() -> record(scope, reply(scope, invalid)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(journal.runs()).isEmpty();
    decisions.finish(record(scope, reply(scope)), false);
    assertThat(planner.plan(journal, root, board, TESTING, products.current(), NOW)).isEmpty();
    assertThat(planner.plan(journal, root, board, TESTING, products.current(),
        NOW.plus(Duration.ofDays(30))).orElseThrow().checks()).hasSize(1);
    final String next = "c".repeat(40);
    when(git.head(board)).thenReturn(next);
    when(git.archives(board, HISTORY, next)).thenReturn(List.of("CA-261220-ABC236"));
    final DreamScope changed = plan();
    assertThat(changed.tickets()).containsExactly("CA-261220-ABC236");
    assertThat(changed.checks()).isEmpty();
  }

  @Test
  void pinsTheRemainingArchiveBatchAndBoundsOverdueChecks() throws IOException {
    final List<String> ids = IntStream.range(0, 18).mapToObj(i -> "ticket-" + (100 + i)).toList();
    when(git.archives(board, "", HISTORY)).thenReturn(ids);
    for (int index = 0; index < 12; index++) {
      product("Requirement " + index);
    }
    final DreamScope first = plan();
    assertThat(first.checks()).hasSize(10);
    assertThat(first.tickets()).containsExactlyElementsOf(ids.subList(0, 16));
    final DreamRunDbo firstRun = record(first, reply(first));
    assertThatThrownBy(this::plan).isInstanceOf(IOException.class);
    decisions.finish(firstRun, false);
    when(git.head(board)).thenReturn("c".repeat(40));
    final DreamScope second = planner.plan(journal, root, board, TESTING, products.current(),
        NOW.plus(Duration.ofDays(1))).orElseThrow();
    assertThat(second.history()).isEqualTo(HISTORY);
    assertThat(second.tickets()).containsExactlyElementsOf(ids.subList(16, 18));
    assertThat(second.checks()).hasSize(2).extracting(DreamCheckDbo::entry)
        .doesNotContainAnyElementsOf(first.checks().stream().map(DreamCheckDbo::entry).toList());
    final DreamRunDbo secondRun = record(second, reply(second));
    decisions.finish(secondRun, false);
    assertThat(secondRun.checkpoint()).isEqualTo(HISTORY);
  }

  @Test
  void automaticallyConsolidatesLessonsAndUpdatesAProductInPlace() throws IOException {
    final MemoryDbo product = product("Preserve filters");
    final LessonDbo original = lessons.create("Old", "Duplicate", CATEGORIES, Optional.empty());
    final LessonDbo survivor = lessons.create("Keep", "Duplicate", CATEGORIES, Optional.empty());
    final DreamFinding update = new DreamFinding(Action.UPDATE, Kind.PRODUCT,
        Optional.of(product.entryId()), Optional.empty(), "Filters", "Workflow",
        "Retain filters on refresh.", FIRST, "Human decision", "Clarify the trigger");
    final DreamFinding merge = new DreamFinding(Action.CONSOLIDATE, Kind.LESSON,
        Optional.of(original.entryId()), Optional.of(survivor.entryId()), "Duplicate", "", "",
        FIRST, "Identical", "Keep one");
    final DreamScope scope = plan();
    final DreamRunDbo run = record(scope, reply(scope, merge, update));
    decisions.finish(run, true);
    open();
    assertThat(journal.reviews(run.id())).extracting(DreamReviewDbo::state)
        .containsExactly(State.AUTOMATIC, State.AUTOMATIC);
    assertThat(lessons.display()).containsExactly(survivor);
    assertThat(products.find(product.entryId()).orElseThrow().memory()).isEqualTo(update.content());
    assertThat(item(run, product).previous()).contains("Preserve filters");
  }

  @Test
  void limitsDiscoveryToSelectedKindsAndLeavesTheArchiveCheckpointAlone() throws IOException {
    assertThatThrownBy(() -> DeepDreamDbo.selected(Set.of(Kind.PRODUCT), true))
        .isInstanceOf(IllegalArgumentException.class);
    products.createCategory("Workflow");
    final DreamScope scope = DreamScope.discover(UUID.randomUUID(), NOW, root, board, TESTING,
        products.current(), DeepDreamDbo.selected(Set.of(Kind.INSTRUCTIONS), false));
    final DreamFinding instructions = new DreamFinding(Action.CREATE, Kind.INSTRUCTIONS,
        Optional.empty(), Optional.empty(), "Filters", "Workflow", "Check the filters.",
        "README.md", "Filters are scoped per board.", "Avoid mixing boards.");
    final DreamFinding lesson = new DreamFinding(Action.CREATE, Kind.LESSON,
        Optional.empty(), Optional.empty(), "Testing", "Workflow", "Test the filters.",
        "README.md", "Filters are scoped per board.", "Test both boards.");
    when(git.file(root, TESTING, "README.md")).thenReturn(true);
    assertThatThrownBy(() -> record(scope, reply(scope, lesson)))
        .isInstanceOf(IllegalArgumentException.class);
    final DreamRunDbo run = record(scope, reply(scope, instructions));
    decisions.finish(run, true);
    assertThat(first(run).state()).isEqualTo(State.PENDING);
    products.saveCategoryInstructions("Workflow", "Human guidance", "");
    decisions.decide(first(run), true);
    assertThat(first(run).state()).isEqualTo(State.STALE);
    assertThat(products.categoryInstructions(CATEGORIES).getFirst().markdown())
        .isEqualTo("Human guidance");
    assertThat(plan().tickets()).contains(FIRST);
    assertThat(plan().fromTesting()).isEmpty();
  }

  private DreamScope plan() throws IOException {
    return planner.plan(journal, root, board, TESTING, products.current(), NOW).orElseThrow();
  }

  private DreamRunDbo record(DreamScope scope, Dream reply) throws IOException {
    final DreamRunDbo run = new DreamRunDbo(scope.id(), scope.at(), scope.testing(),
        scope.base(), scope.history(), scope.after(), scope.catalog().revision(),
        scope.description(), reply.examined(), true, scope.discovery());
    journal.record(run, scope.checks(), proposals.validate(scope, reply, journal));
    return run;
  }

  private DreamReviewDbo first(DreamRunDbo run) throws IOException {
    return journal.reviews(run.id()).getFirst();
  }

  private DreamReviewDbo item(DreamRunDbo run, MemoryDbo entry) throws IOException {
    return journal.reviews(run.id()).stream().filter(row -> row.entry().equals(entry.entryId()))
        .findFirst().orElseThrow();
  }

  private MemoryDbo product(String text) {
    return products.createProduct(text, CATEGORIES, text);
  }

  private static Dream reply(DreamScope scope, DreamFinding... findings) {
    return new Dream("Checked", scope.checks().stream().map(DreamCheckDbo::entry).toList(),
        scope.tickets(), List.of(findings));
  }

  private static DreamFinding finding(Action action, MemoryDbo entry) {
    return new DreamFinding(action, Kind.PRODUCT, Optional.of(entry.entryId()), Optional.empty(),
        entry.title(), "", "", FIRST, "Reviewed tests", "Decision");
  }
}

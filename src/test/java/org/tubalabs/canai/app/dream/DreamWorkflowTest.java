package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.dream.DreamRequest.Range;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.report.DreamLog;
import org.tubalabs.canai.app.settings.DreamApprovalDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.DreamCatalog;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;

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
  static Path disk;
  private FileSystem boardFiles;
  private Path root;
  private Path board;
  private Path log;
  private DreamJournal journal;
  private MemoryService products;
  private LessonService lessons;
  private DreamCatalog catalog;
  private DreamDecisions decisions;

  @BeforeEach
  void setup(TestInfo test) throws IOException {
    if (test.getTags().contains("native-filesystem")) {
      root = Files.createTempDirectory(disk, "dream");
    } else {
      boardFiles = InMemoryBoards.boardFiles();
      root = boardFiles.getPath("/dream");
    }
    open();
  }

  @AfterEach
  void close() throws IOException {
    if (boardFiles != null) {
      boardFiles.close();
    }
  }

  private void open() throws IOException {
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
  @Tag("native-filesystem")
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
            "repositoryRelevance":"Filters change during board polling.",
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
  @Tag("native-filesystem")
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
    assertThat(products.find(stale.entryId()).orElseThrow().memorySummary())
        .isEqualTo("Human edit");
    assertThat(products.getMemories()).hasSize(3);
  }

  @Test
  @Tag("native-filesystem")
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
        NOW.plus(Duration.ofDays(30)))).isEmpty();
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
  @Tag("native-filesystem")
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
  void keepsOnlySupportedUpdatesToExistingProductKnowledge() throws IOException {
    final MemoryDbo existing = product("Preserve filters");
    final DreamScope scope = plan();
    final String suggestion = """
        {"kind":"PRODUCT","summary":"Filters","category":"Workflow","content":"Keep filters.",
         "citation":"CA-261218-ABC234","evidence":"Feedback","reason":"Avoid resets",
         "quote":"Keep filters","source":"User feedback","justification":"Explicit request",
         "action":"%s"%s}
        """;
    final String update = suggestion.formatted("UPDATE",
        ",\"target\":\"" + existing.entryId() + "\"");
    final Dream reply = (Dream) new PromptContracts()
        .forRequest(ReplyKind.DREAMING, List.of(), List.of()).validate("""
            {"examined":"Feedback","checked":["%s"],"generality":{"%s":4},
             "tickets":["CA-261218-ABC234","CA-261219-ABC235"],"findings":[%s,%s,%s]}
            """.formatted(existing.entryId(), existing.entryId(),
                suggestion.formatted("CREATE", ""), update.replace("Explicit request", " "),
                update));
    final DreamRunDbo run = record(scope, reply);
    decisions.finish(run, false);
    assertThat(journal.reviews(run.id())).singleElement().satisfies(review -> {
      assertThat(review.entry()).isEqualTo(existing.entryId());
      assertThat(review.finding().action()).isEqualTo(Action.UPDATE);
      assertThat(review.state()).isEqualTo(State.PENDING);
    });
  }

  @Test
  void discoveryCanReportCoverageWithoutProposingKnowledge() throws IOException {
    products.createCategory("Workflow");
    final DeepDreamDbo selection = DeepDreamDbo.selected(Set.of(Kind.PRODUCT, Kind.LESSON), false);
    final DreamScope scope = DreamScope.discover(UUID.randomUUID(), NOW, root, board, TESTING,
        products.current(), selection).toBuilder().files(List.of(new DreamFile("guide", TESTING)))
        .build();
    assertThat(scope.prompt()).contains("Discover only the selected kinds", "CREATE only",
        "PRODUCT, LESSON",
        "For LESSON, apply the Knowledge findings criteria below even on an empty board",
        "All proposals await human review");
    final Dream reply = (Dream) new PromptContracts().discovery().validate("""
        {"examined":"Only a redundant Title field was removed.","checked":[],"tickets":[],
        "files":["guide"],"findings":[]}
        """);
    final DreamRunDbo run = record(scope, reply);
    assertThat(journal.reviews(run.id())).isEmpty();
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
    final DreamRunDbo run = record(scope, reply(scope, lesson, instructions));
    assertThat(journal.reviews(run.id())).extracting(DreamReviewDbo::finding)
        .containsExactly(instructions);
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

  @Test
  @Tag("native-filesystem")
  void coversNewAndChangedFilesOnceWithoutTickets() throws IOException {
    when(git.archives(board, "", HISTORY)).thenReturn(List.of());
    final List<DreamFile> files = IntStream.range(0, 35)
        .mapToObj(i -> new DreamFile("src/" + i, TESTING)).toList();
    when(git.tree(root, TESTING)).thenReturn(files);
    final DreamScope first = plan();
    assertThat(first.files()).containsExactlyElementsOf(files.subList(0, 24));
    assertThatThrownBy(() -> record(first, reply(first)))
        .isInstanceOf(IllegalArgumentException.class);
    open();
    when(git.archives(board, "", HISTORY)).thenReturn(List.of());
    assertThat(plan().files()).isEqualTo(first.files());
    decisions.finish(record(first, covered(first, List.of())), false);
    open();
    final DreamScope last = plan();
    assertThat(last.files()).containsExactlyElementsOf(files.subList(24, 35));
    decisions.finish(record(last, covered(last, List.of())), false);
    assertThat(planner.plan(journal, root, board, TESTING, products.current(), NOW)).isEmpty();
    final String next = "d".repeat(40);
    final List<DreamFile> changed = new ArrayList<>(files);
    changed.set(10, new DreamFile("src/10", next));
    changed.add(new DreamFile("src/new", next));
    when(git.tree(root, next)).thenReturn(changed);
    final DreamScope direct = planner.plan(journal, root, board, next, products.current(), NOW)
        .orElseThrow();
    assertThat(direct.files()).containsExactly(changed.get(10), changed.getLast());
    final DreamFinding invalid = create(Kind.LESSON, "Filters", "nested/AGENTS.override.md");
    assertThatThrownBy(() -> record(direct, covered(direct, List.of(invalid))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void reservesRoomForOlderFilesDuringLargeChanges() throws IOException {
    when(git.archives(board, "", HISTORY)).thenReturn(List.of());
    final List<DreamFile> old = IntStream.range(0, 48)
        .mapToObj(i -> new DreamFile("old/" + i, TESTING)).toList();
    when(git.tree(root, TESTING)).thenReturn(old);
    final DreamScope first = plan();
    decisions.finish(record(first, covered(first, List.of())), false);
    final String next = "d".repeat(40);
    final List<DreamFile> files = new ArrayList<>();
    for (int index = 0; index < 36; index++) {
      files.add(new DreamFile("new/" + index, next));
    }
    files.addAll(old);
    when(git.tree(root, next)).thenReturn(files);
    final DreamScope changed = planner.plan(journal, root, board, next, products.current(), NOW)
        .orElseThrow();
    assertThat(changed.files()).hasSize(24).containsAll(files.subList(0, 12))
        .containsAll(old.subList(24, 36));
  }

  @Test
  @Tag("native-filesystem")
  void resumesDiscoveryWithCategoriesAndReportsAllFindingsTogether() throws IOException {
    final List<DreamFile> tree = IntStream.range(0, 70)
        .mapToObj(i -> new DreamFile("src/" + i, TESTING)).toList();
    final DreamScope full = DreamScope.discover(UUID.randomUUID(), NOW, root, board, TESTING,
        products.current(), DeepDreamDbo.selected(Set.of(Kind.values()), true))
        .toBuilder().files(tree).build();
    final DreamPages pages = new DreamPages(full, journal, Map.of());
    final UUID exchange = UUID.randomUUID();
    final Dream sample = covered(pages.current(),
        List.of(create(Kind.CATEGORY, "Filters", "src/0")));
    pages.combined(sample);
    pages.save(exchange, sample);
    open();
    assertThat(journal.runs()).isEmpty();
    final DreamPages resumed = new DreamPages(full, journal, Map.of());
    assertThat(resumed.recorded(exchange)).isTrue();
    assertThat(resumed.categories()).contains("Filters");
    assertThat(resumed.current().files()).containsExactlyElementsOf(tree.subList(64, 70));
    assertThatThrownBy(() -> resumed.combined(sample)).isInstanceOf(IllegalArgumentException.class);
    final Dream combined = resumed.combined(covered(resumed.current(),
        List.of(create(Kind.PRODUCT, "Filters", "src/65"),
            create(Kind.LESSON, "Filters", "src/65"))));
    final DreamRunDbo run = record(full, combined);
    decisions.finish(run, true);
    assertThat(journal.coverage(run.id())).isEqualTo(tree);
    assertThat(journal.reviews(run.id())).hasSize(3).allMatch(DreamReviewDbo::open);
    assertThat(new DreamPages(full.toBuilder().id(UUID.randomUUID()).build(), journal, Map.of())
        .current().files()).isEqualTo(tree.subList(0, 64));
  }

  @Test
  @Tag("native-filesystem")
  void rejectsOnlyRemainingSuggestionsInTheSelectedRun() throws IOException {
    when(git.file(root, TESTING, "guide")).thenReturn(true);
    final DreamScope scope = DreamScope.discover(UUID.randomUUID(), NOW, root, board, TESTING,
        products.current(), DeepDreamDbo.selected(Set.of(Kind.values()), true));
    final DreamRunDbo first = record(scope, reply(scope, create(Kind.CATEGORY, "Board", "guide"),
        create(Kind.INSTRUCTIONS, "Board", "guide"), create(Kind.LESSON, "Board", "guide")));
    decisions.finish(first, true);
    edit(first, Kind.CATEGORY, "Board", DreamEdit.Action.ACCEPT, "", "");
    assertThat(journal.reviews(first.id()).stream().filter(DreamReviewDbo::open)).hasSize(2);
    assertThat(products.getMemories()).isEmpty();
    edit(first, Kind.INSTRUCTIONS, "Board", DreamEdit.Action.ACCEPT, "", "");
    final DreamScope next = scope.toBuilder().id(UUID.randomUUID())
        .catalog(products.current()).build();
    final DreamRunDbo second = record(next, reply(next, create(Kind.CATEGORY, "Search", "guide"),
        create(Kind.LESSON, "Search", "guide").toBuilder().content("Search by title").build()));
    decisions.finish(second, true);
    edit(second, Kind.CATEGORY, "Search", DreamEdit.Action.MERGE, "Board", "");
    edit(first, Kind.LESSON, "Board", DreamEdit.Action.REJECT_ALL, "", "");
    open();
    assertThat(products.listCategories()).containsExactly("Board");
    assertThat(products.categoryInstructions(List.of("Board"))).singleElement().satisfies(entry ->
        assertThat(entry.markdown()).isEqualTo("Edited"));
    assertThat(journal.reviews(first.id())).extracting(DreamReviewDbo::state)
        .containsExactlyInAnyOrder(State.ACCEPTED, State.ACCEPTED, State.REJECTED);
    assertThat(journal.reviews(second.id())).filteredOn(DreamReviewDbo::open)
        .singleElement().satisfies(row -> assertThat(row.category()).isEqualTo("Board"));
  }

  @Test
  @Tag("native-filesystem")
  void mergesMovesAndResolvesInstructionConflictsExplicitly() throws IOException {
    products.createCategory("Board");
    products.saveCategoryInstructions("Board", "Original", "");
    when(git.file(root, TESTING, "guide")).thenReturn(true);
    final DreamScope scope = DreamScope.discover(UUID.randomUUID(), NOW, root, board, TESTING,
        products.current(), DeepDreamDbo.selected(Set.of(Kind.values()), false));
    final DreamRunDbo run = record(scope, reply(scope, create(Kind.CATEGORY, "Filters", "guide"),
        create(Kind.CATEGORY, "Search", "guide"), create(Kind.LESSON, "Filters", "guide"),
        create(Kind.INSTRUCTIONS, "Search", "guide"),
        create(Kind.LESSON, "Filters", "guide").toBuilder().content("Different advice").build()));
    decisions.finish(run, false);
    edit(run, Kind.CATEGORY, "Filters", DreamEdit.Action.MERGE, "Search", "");
    open();
    edit(run, Kind.CATEGORY, "Search", DreamEdit.Action.RENAME, "Queries", "");
    assertThat(products.listCategories()).contains("Queries").doesNotContain("Filters", "Search");
    assertThat(products.getMemories()).isEmpty();
    edit(run, Kind.INSTRUCTIONS, "Queries", DreamEdit.Action.MOVE, "Board", "");
    assertThatThrownBy(() -> edit(run, Kind.INSTRUCTIONS, "Board", DreamEdit.Action.ACCEPT, "", ""))
        .isInstanceOf(IllegalArgumentException.class);
    final CategoryInstructionsDbo current = products.categoryInstructions(List.of("Board"))
        .getFirst();
    assertThat(current.markdown()).isEqualTo("Original");
    edit(run, Kind.INSTRUCTIONS, "Board", DreamEdit.Action.ACCEPT, "", current.revision());
    edit(run, Kind.LESSON, "Queries", DreamEdit.Action.ACCEPT, "", "");
    edit(run, Kind.LESSON, "Queries", DreamEdit.Action.REJECT_ALL, "", "");
    open();
    assertThat(lessons.display()).singleElement().satisfies(value -> {
      assertThat(value.content()).isEqualTo("Edited");
      assertThat(value.categories()).containsExactly("Queries");
    });
    assertThat(products.categoryInstructions(List.of("Board")).getFirst().markdown())
        .isEqualTo("Edited");
    assertThat(journal.reviews(run.id())).filteredOn(item -> item.finding().kind() == Kind.LESSON
        && item.state() == State.ACCEPTED)
        .singleElement().satisfies(item -> {
          assertThat(item.original().orElseThrow().category()).isEqualTo("Filters");
          assertThat(item.finding().content()).isEqualTo("Edited");
          assertThat(item.state()).isEqualTo(State.ACCEPTED);
        });
    assertThat(journal.reviews(run.id())).noneMatch(DreamReviewDbo::open);
  }

  private void edit(DreamRunDbo run, Kind kind, String category, DreamEdit.Action action,
      String destination, String instructions) throws IOException {
    final DreamReports.Report report = new DreamReports.Report(run, List.of(),
        journal.reviews(run.id()), true);
    final DreamGroup group = report.groups().stream().filter(g -> g.name().equals(category))
        .findFirst().orElseThrow();
    final UUID id = group.items().stream().filter(row -> row.finding().kind() == kind)
        .findFirst().orElseThrow().id();
    new DreamEditor(journal, decisions, products).apply(report, id, new DreamEdit(action,
        group.revision(), destination, "New", "Edited", Optional.empty(), instructions));
  }

  private static DreamFinding create(Kind kind, String category, String path) {
    return new DreamFinding(Action.CREATE, kind, Optional.empty(), Optional.empty(), "Filters",
        category, "Draft " + kind, path, "Desktop keeps filters. Mobile clears them.",
        "The intended behaviour is unclear.");
  }

  private static Dream covered(DreamScope scope, List<DreamFinding> findings) {
    return new Dream("Checked", List.of(), List.of(), findings, Map.of(),
        scope.files().stream().map(DreamFile::path).toList());
  }

  @Test
  void keepsDistinctFindingsWithIdenticalSummariesAcrossAllModes() throws IOException {
    final PromptContracts contracts = new PromptContracts();
    products.createCategory("Filters");
    final DreamFile file = new DreamFile("guide", TESTING);
    final String template = """
        {"action":"CREATE","kind":"LESSON","summary":"Filters","category":"Filters",
        "repositoryRelevance":"The filter poll can overlap requests.",
        "content":"Filter %s","citation":"guide","evidence":"Line %s","reason":"Clarify"}
        """;
    for (int mode = 0; mode < 3; mode++) {
      final int start = mode * 31;
      final String items = IntStream.range(start, start + 31)
          .mapToObj(i -> template.formatted(i, i)).collect(Collectors.joining(","));
      final boolean deep = mode == 2;
      final String json = """
          {"examined":"Guide","checked":[],"tickets":[],"files":["guide"],%s
          "findings":[%s,%s]}
          """.formatted(deep ? "" : "\"generality\":{},", items, template.formatted(start, 999));
      final Dream reply = (Dream) (deep ? contracts.discovery()
          : contracts.forRequest(ReplyKind.DREAMING, List.of(), List.of())).validate(json);
      final DreamScope scope = DreamScope.discover(UUID.randomUUID(), NOW, root, board, TESTING,
          products.current(), DeepDreamDbo.selected(Set.of(Kind.LESSON), false)).toBuilder()
          .discovery(deep ? Optional.of(DeepDreamDbo.selected(Set.of(Kind.LESSON), false))
              : Optional.empty()).files(List.of(file)).build();
      final DreamRunDbo run = record(scope, reply);
      decisions.finish(run, mode == 0);
      final List<DreamReviewDbo> reviews = journal.reviews(run.id());
      assertThat(reviews).hasSize(31).extracting(review -> review.finding().content())
          .containsExactlyInAnyOrderElementsOf(IntStream.range(start, start + 31)
              .mapToObj(i -> "Filter " + i).toList());
      assertThat(reviews).extracting(DreamReviewDbo::state)
          .containsOnly(mode == 0 ? State.AUTOMATIC : State.PENDING);
      assertThat(proposals.validate(scope, reply, journal)).isEmpty();
    }
  }

  private DreamScope plan() throws IOException {
    return planner.plan(journal, root, board, TESTING, products.current(), NOW).orElseThrow();
  }

  @Test
  void acceptsEditedProductFindingAsIndependentAdviceWithoutPublishing() throws IOException {
    final MemoryDbo entry = product("Keep filters");
    final DreamScope scope = plan();
    final DreamFinding update = create(Kind.PRODUCT, "Workflow", FIRST).toBuilder()
        .action(Action.UPDATE).target(Optional.of(entry.entryId())).build();
    final DreamRunDbo run = record(scope, reply(scope, update));
    decisions.finish(run, false);
    edit(run, Kind.PRODUCT, "Workflow", DreamEdit.Action.LESSON, "", "");
    open();
    assertThat(products.find(entry.entryId())).contains(entry);
    final DreamReviewDbo accepted = first(run);
    assertThat(accepted.state()).isEqualTo(State.ACCEPTED);
    assertThat(accepted.original()).contains(update);
    assertThat(accepted.publicSummary()).isEmpty();
    assertThat(accepted.asLesson()).isTrue();
    assertThat(lessons.list()).singleElement().satisfies(lesson -> {
      assertThat(lesson.entryId()).isEqualTo(accepted.id()).isNotEqualTo(entry.entryId());
      assertThat(lesson.summary()).isEqualTo("New");
      assertThat(lesson.content()).isEqualTo("Edited");
      assertThat(lesson.categories()).containsExactly("Workflow");
    });
    assertThat(proposals.validate(scope, reply(scope, update), journal)).isEmpty();
  }

  @Test
  void organizesAlternateNamesAndMisfiledEntriesThroughTheReviewGroup() throws IOException {
    final MemoryDbo entry = product("Keep filters");
    products.createCategory("Filters");
    final DreamApprovalDbo policy = new DreamApprovalDbo(false, false, false);
    final DreamScope scope = plan().toBuilder().task(Optional.of(new DreamTaskDbo(
        DreamAssignment.ORGANIZE, false, "", policy))).build();
    final DreamFinding move = create(Kind.PRODUCT, "Filters", FIRST).toBuilder()
        .action(Action.UPDATE).target(Optional.of(entry.entryId())).content(entry.memory()).build();
    final DreamFinding alias = create(Kind.INSTRUCTIONS, "Filters", FIRST).toBuilder()
        .content("Also known as Search filters").build();
    final DreamRunDbo run = record(scope, reply(scope, move, alias));
    decisions.finish(run, policy::allows);
    final DreamReports.Report report = new DreamReports.Report(run, scope.checks(),
        journal.reviews(run.id()), true);
    final DreamGroup group = report.groups().getFirst();
    assertThat(group.approvable()).extracting(DreamReviewDbo::entry).containsExactly(entry.entryId());
    new DreamEditor(journal, decisions, products).apply(report, item(run, entry).id(),
        new DreamEdit(DreamEdit.Action.ACCEPT_ALL, group.revision(), "", "", null,
            Optional.empty(), ""));
    open();
    assertThat(products.find(entry.entryId()).orElseThrow().category()).containsExactly("Filters");
    assertThat(journal.reviews(run.id())).filteredOn(DreamReviewDbo::open)
        .extracting(DreamReviewDbo::finding).containsExactly(alias);
    assertThatThrownBy(() -> scope.allowed(List.of(create(Kind.PRODUCT, "Filters", FIRST))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void checksEachAssignmentIndependentlyAndResumesFullReviewPages() throws IOException {
    final DreamApprovalDbo policy = new DreamApprovalDbo(false, false, false);
    final List<DreamFile> tree = IntStream.range(0, 65)
        .mapToObj(i -> new DreamFile("src/" + i, TESTING)).toList();
    when(git.tree(root, TESTING)).thenReturn(tree);
    for (final DreamAssignment assignment : DreamAssignment.values()) {
      final DreamTaskDbo task = new DreamTaskDbo(assignment, false, "", policy);
      final DreamScope batch = planner.scope(journal, root, board, TESTING, products.current(),
          NOW, Optional.empty(), Optional.of(task));
      assertThat(batch.prompt()).contains(assignment.instructions, "src/0");
      assertThat(batch.files()).hasSize(24);
      assertThat(batch.tickets()).hasSize(2);
      final Dream answer = new Dream("Nothing missing", List.of(), batch.tickets(), List.of(),
          Map.of(), batch.files().stream().map(DreamFile::path).toList());
      decisions.finish(record(batch, answer), false);
      final DreamScope next = planner.scope(journal, root, board, TESTING, products.current(),
          NOW.plus(Duration.ofDays(31)), Optional.empty(), Optional.of(task));
      assertThat(next.files()).doesNotContainAnyElementsOf(batch.files());
      assertThat(next.tickets()).isEmpty();
    }
    final DreamScope full = planner.scope(journal, root, board, TESTING, products.current(),
        NOW, Optional.empty(), Optional.of(new DreamTaskDbo(DreamAssignment.DISCOVER,
            true, "", policy)));
    final FullReview pages = new FullReview(full, journal);
    final UUID exchange = UUID.randomUUID();
    pages.save(exchange, new Dream("Reviewed", List.of(), full.tickets(), List.of(), Map.of(),
        pages.current().files().stream().map(DreamFile::path).toList()));
    final FullReview resumed = new FullReview(full, new DreamJournal(log));
    assertThat(resumed.recorded(exchange)).isTrue();
    assertThat(resumed.current().files()).containsExactly(tree.getLast());
    assertThat(resumed.combined(covered(resumed.current(), List.of())).files()).hasSize(65);
  }

  @Test
  void appliesOnlyAuthorizedChangesAndRetainsRemovalDecisions() throws IOException {
    for (int mask = 0; mask < 8; mask++) {
      final DreamApprovalDbo policy = new DreamApprovalDbo((mask & 1) != 0, (mask & 2) != 0,
          (mask & 4) != 0);
      final MemoryDbo old = product("Obsolete " + mask);
      final MemoryDbo broken = product("Regression " + mask);
      final LessonDbo advice = lessons.create("Old", "Advice " + mask, CATEGORIES,
          Optional.empty());
      final DreamScope scope = plan().toBuilder().task(Optional.of(new DreamTaskDbo(
          DreamAssignment.CLEAN_UP, false, "", policy))).build();
      final DreamFinding remove = finding(Action.REMOVE, old);
      final DreamFinding lesson = remove.toBuilder().kind(Kind.LESSON)
          .target(Optional.of(advice.entryId())).build();
      final DreamRunDbo run = record(scope, reply(scope, remove, lesson,
          finding(Action.REGRESSION, broken)));
      decisions.finish(run, policy::allows);
      open();
      assertThat(item(run, broken).state()).isEqualTo(State.REGRESSION);
      assertThat(products.find(old.entryId()).isEmpty())
          .isEqualTo(policy.products() && policy.deletions());
      assertThat(lessons.find(advice.entryId()).isEmpty())
          .isEqualTo(policy.lessons() && policy.deletions());
      assertThat(item(run, old).previous()).contains(old.memory());
      assertThat(item(run, old).state()).isEqualTo(policy.products() && policy.deletions()
          ? State.AUTOMATIC : State.PENDING);
      final DreamScope discovery = scope.toBuilder().id(UUID.randomUUID()).checks(List.of())
          .task(Optional.of(new DreamTaskDbo(DreamAssignment.DISCOVER, false, "", policy)))
          .build();
      final DreamFinding rule = create(Kind.PRODUCT, "Workflow", FIRST).toBuilder()
          .content("Rule " + mask).build();
      final DreamFinding tip = create(Kind.LESSON, "Workflow", FIRST).toBuilder()
          .content("Tip " + mask).build();
      final DreamRunDbo additions = record(discovery, reply(discovery, rule, tip));
      decisions.finish(additions, policy::allows);
      for (final DreamReviewDbo row : journal.reviews(additions.id())) {
        assertThat(row.state() == State.AUTOMATIC).isEqualTo(row.finding().kind() == Kind.PRODUCT
            ? policy.products() : policy.lessons());
        if (row.open()) {
          decisions.decide(row, true);
          assertThat(journal.review(row.run(), row.id()).state()).isEqualTo(State.ACCEPTED);
        }
      }
      assertThat(proposals.validate(discovery, reply(discovery, rule, tip), journal)).isEmpty();
    }
  }

  @Test
  void targetsJobsAndCategoriesWithoutLosingOtherWork() throws IOException {
    final MemoryDbo item = product("Keep selection");
    final MemoryDbo other = products.createProduct("Ordering", List.of("UI"), "Sort");
    final DreamFile file = new DreamFile("example.md", TESTING);
    when(git.tree(root, TESTING)).thenReturn(List.of(file));
    when(git.archives(board, "", HISTORY)).thenReturn(List.of());
    final DreamAssignment job = DreamAssignment.CLEAN_UP;
    final Set<String> one = Set.of("Workflow");
    final DreamScope first = select(job, one, Range.CHANGES).getFirst();
    assertThat(first.checks()).extracting(DreamCheckDbo::entry).containsExactly(item.entryId());
    assertThatThrownBy(() -> first.allowed(List.of(finding(Action.REMOVE, other))))
        .isInstanceOf(IllegalArgumentException.class);
    complete(first);
    assertThat(select(job, one, Range.CHANGES)).isEmpty();
    assertThat(select(job, one, Range.ALL).getFirst().files()).containsExactly(file);
    assertThat(select(job, Set.of("UI", "Workflow"), Range.CHANGES)).singleElement()
        .satisfies(scope -> {
          assertThat(scope.checks()).extracting(DreamCheckDbo::entry)
              .containsExactly(other.entryId());
          assertThat(scope.files()).containsExactly(file);
        });
    assertThat(select(DreamAssignment.DISCOVER, Set.of(), Range.CHANGES).getFirst().checks())
        .hasSize(2);
  }

  @Test
  void datedReviewPinsBothHistoriesAndLeavesEarlierVersionsOutstanding() throws IOException {
    final MemoryDbo old = product("Earlier");
    final MemoryDbo current = product("Today");
    final Instant start = LocalDate.of(2020, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant();
    final DreamFile earlier = new DreamFile("earlier", TESTING);
    final DreamFile recent = new DreamFile("recent", TESTING);
    when(git.before(board, HISTORY, start)).thenReturn("board-base");
    when(git.before(root, TESTING, start)).thenReturn("source-base");
    when(git.tree(root, "source-base")).thenReturn(List.of(earlier));
    when(git.tree(root, TESTING)).thenReturn(List.of(earlier, recent));
    when(git.changedPaths(board, "board-base", HISTORY))
        .thenReturn(Set.of(products.repositoryPath(current.memoryId()).orElseThrow()));
    when(git.archives(board, "board-base", HISTORY)).thenReturn(List.of(FIRST));
    final DreamAssignment job = DreamAssignment.DISCOVER;
    final DreamScope dated = select(job, Set.of(), Range.DATE).getFirst();
    assertThat(dated.files()).containsExactly(recent);
    assertThat(dated.tickets()).containsExactly(FIRST);
    assertThat(dated.checks()).extracting(DreamCheckDbo::entry).containsExactly(current.entryId());
    complete(dated);
    final DreamScope remaining = select(job, Set.of(), Range.CHANGES).getFirst();
    assertThat(remaining.files()).containsExactly(earlier);
    assertThat(remaining.tickets()).containsExactly("CA-261219-ABC235");
    assertThat(remaining.checks()).extracting(DreamCheckDbo::entry).containsExactly(old.entryId());
  }

  @Test
  void targetedFeedbackLeavesOtherAndUnassignedTicketsAvailable() throws IOException {
    product("Keep selection");
    products.createCategory("UI");
    final String other = "CA-261219-ABC235";
    final String unassigned = "CA-261219-ABC236";
    when(git.archives(board, "", HISTORY)).thenReturn(List.of(FIRST, other, unassigned));
    when(git.categories(board, HISTORY, FIRST)).thenReturn(Set.of("Workflow"));
    when(git.categories(board, HISTORY, other)).thenReturn(Set.of("UI"));
    final DreamAssignment job = DreamAssignment.DISCOVER;
    final DreamScope first = select(job, Set.of("Workflow"), Range.CHANGES).getFirst();
    assertThat(first.tickets()).containsExactly(FIRST);
    complete(first);
    final List<DreamScope> remaining = select(job, Set.of(), Range.CHANGES);
    assertThat(remaining).flatExtracting(DreamScope::tickets)
        .containsExactlyInAnyOrder(other, unassigned);
    for (final DreamScope scope : remaining) {
      complete(scope);
    }
    assertThat(select(job, Set.of(), Range.CHANGES)).isEmpty();
  }

  private List<DreamScope> select(DreamAssignment job, Set<String> categories, Range range)
      throws IOException {
    final DreamRequest request = new DreamRequest(Set.of(job), categories, range,
        range == Range.DATE ? Optional.of(LocalDate.of(2020, 1, 1)) : Optional.empty());
    return planner.select(journal, root, board, TESTING, products.current(), request, NOW)
        .scopes(job, journal.maintenanceRuns(), products.categoryInstructions(
            products.listCategories()), "", new DreamApprovalDbo(false, false, false), false,
            products);
  }

  private void complete(DreamScope scope) throws IOException {
    journal.pin(new TicketId(FIRST), scope, false, Map.of());
    decisions.finish(record(scope, new Dream("Reviewed",
        scope.checks().stream().map(DreamCheckDbo::entry).toList(), scope.tickets(), List.of(),
        scope.checks().stream().collect(Collectors.toMap(DreamCheckDbo::entry, key -> 3)),
        scope.files().stream().map(DreamFile::path).toList())), false);
  }

  private DreamRunDbo record(DreamScope scope, Dream reply) throws IOException {
    final DreamRunDbo run = new DreamRunDbo(scope.id(), scope.at(), scope.testing(),
        scope.base(), scope.history(), scope.after(), scope.catalog().revision(),
        scope.description(), reply.examined(), true, scope.discovery(), scope.task());
    journal.record(run, scope.checks(), proposals.validate(scope, reply, journal), scope.files());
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
        entry.memorySummary(), "", "", FIRST, "Reviewed tests", "Decision");
  }
}

package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamRequest.Range;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.categories.CategoryScan;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.CategoryNames;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Component
@RequiredArgsConstructor
public final class DreamMaintenance {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final GitInvestigation git;
  private final DreamPlanner planner;
  private final DreamReports reports;
  private final HarnessRegistry harnesses;

  public synchronized TicketId discover(BoardBaseDbo board, String branch, Set<Kind> choices)
      throws IOException {
    memories.requireEnabled(board);
    if (tickets.forBoard(board).tickets().listActive().stream()
        .anyMatch(ticket -> ticket.type() == TicketType.DREAMING)) {
      throw new IllegalArgumentException("Dreaming is already active. Check the board and "
          + "finish that review before starting another.");
    }
    if (!settings.loadBranches(board).testingBranch().equals(Optional.of(branch))) {
      throw new IllegalArgumentException("The testing branch changed. Review branches again.");
    }
    final DreamJournal journal = new DreamJournal(reports.directory(board));
    reports.recover(board, journal);
    final MemoryService products = memories.forBoard(board);
    final KnowledgeVersion catalog;
    final Map<String, List<String>> names;
    synchronized (products) {
      catalog = products.current();
      names = CategoryNames.alternate(products.categoryInstructions(catalog.categories()));
    }
    final DeepDreamDbo selection = DeepDreamDbo.selected(choices, catalog.categories().isEmpty());
    final Path source = boards.sourceCheckoutDirectory(board);
    final String commit = git.refresh(source, boards.remote(board), branch);
    final DreamScope scope = DreamScope.discover(UUID.randomUUID(), Instant.now(), source,
        boards.boardCheckoutDirectory(board), commit, catalog, selection);
    return queue(board, journal, scope, settings.dreaming(board), true, names);
  }

  public TicketId reviewAll(BoardBaseDbo board) throws IOException {
    return discover(board, settings.loadBranches(board).testingBranch()
        .orElseThrow(() -> new IllegalArgumentException("Choose a testing branch.")),
        Set.of(Kind.CATEGORY, Kind.INSTRUCTIONS, Kind.PRODUCT, Kind.LESSON));
  }

  public TicketId runNow(BoardBaseDbo board) throws IOException {
    return runNow(board, new DreamRequest(EnumSet.allOf(DreamAssignment.class), Set.of(),
        Range.ALL, Optional.empty())).orElseThrow();
  }

  public synchronized Optional<TicketId> runNow(BoardBaseDbo board, DreamRequest request)
      throws IOException {
    memories.requireEnabled(board);
    final Optional<TicketMetadata> active = tickets.forBoard(board).tickets().listActive().stream()
        .filter(ticket -> ticket.type() == TicketType.DREAMING)
        .min(Comparator.comparing(ticket -> ticket.id().value()));
    if (active.isPresent()) {
      return Optional.of(active.orElseThrow().id());
    }
    final DreamJournal journal = new DreamJournal(reports.directory(board));
    reports.recover(board, journal);
    return assignments(board, journal, settings.dreaming(board), Clock.systemDefaultZone(),
        request, false).stream().min(Comparator.comparing(TicketId::value));
  }

  synchronized void maintain(BoardBaseDbo board, Clock clock) throws IOException {
    if (memories.disabled(board)) {
      return;
    }
    final ZonedDateTime now = ZonedDateTime.now(clock);
    final DreamSettingsDbo policy = settings.dreaming(board);
    final Path directory = reports.directory(board);
    if (!policy.open(now) && Files.notExists(directory.resolve("dreaming"))) {
      return;
    }
    final DreamJournal journal = new DreamJournal(directory);
    reports.recover(board, journal);
    if (!policy.open(now) || busy(board)) {
      return;
    }
    final Set<DreamAssignment> jobs = EnumSet.allOf(DreamAssignment.class);
    jobs.removeIf(job -> !job.enabled(policy.jobs()));
    assignments(board, journal, policy, clock, new DreamRequest(jobs, Set.of(),
        policy.jobs().changesOnly() ? Range.CHANGES : Range.ALL, Optional.empty()), true);
    reports.succeeded(board);
  }

  private List<TicketId> assignments(BoardBaseDbo board, DreamJournal journal,
      DreamSettingsDbo policy, Clock clock, DreamRequest request, boolean scheduled)
      throws IOException {
    final Instant start = windowStart(policy, ZonedDateTime.now(clock)).toInstant();
    final List<DreamRunDbo> runs = journal.maintenanceRuns();
    final List<DreamScope> planned = new ArrayList<>();
    final KnowledgeVersion catalog = memories.current(board);
    final List<CategoryInstructionsDbo> documents = memories.forBoard(board)
        .categoryInstructions(catalog.categories());
    final String revision = UUID.nameUUIDFromBytes(TicketYaml.bytes(documents)).toString();
    DreamSelection selection = null;
    for (final DreamAssignment assignment : DreamAssignment.values()) {
      if (!request.jobs().contains(assignment) || scheduled && runs.stream().anyMatch(run ->
          !run.at().isBefore(start) && run.task().filter(task -> task.assignment() == assignment
              && task.range().map(DreamRangeDbo::scheduled).orElse(true)).isPresent())) {
        continue;
      }
      if (selection == null) {
        selection = planner.select(journal, boards.sourceCheckoutDirectory(board),
            boards.boardCheckoutDirectory(board), testing(board), catalog, request,
            clock.instant());
      }
      planned.addAll(selection.scopes(assignment, runs, documents, revision, policy.approval(),
          scheduled, memories.forBoard(board)));
    }
    final List<TicketId> queued = new ArrayList<>();
    if (scheduled && (busy(board) || !policy.equals(settings.dreaming(board))
        || !policy.open(ZonedDateTime.now(clock)))) {
      return queued;
    }
    for (final DreamScope scope : planned) {
      if (scope.task().orElseThrow().assignment() == DreamAssignment.ORGANIZE) {
        final CategoryScan scan = new CategoryConsolidation(tickets.forBoard(board),
            memories.forBoard(board)).scan();
        final DreamRangeDbo range = scope.task().get().range().orElseThrow();
        journal.categories(scope.id(), range.all() ? scan : new CategoryScan(scan.categories()
            .stream().filter(row -> range.revisions().containsKey(row.name())).toList()));
      }
      queued.add(queue(board, journal, scope, policy, !scheduled,
          CategoryNames.alternate(documents)));
    }
    return queued;
  }

  private String testing(BoardBaseDbo board) throws IOException {
    final String branch = settings.loadBranches(board).testingBranch()
        .orElseThrow(() -> new IllegalArgumentException("Choose a testing branch."));
    return git.refresh(boards.sourceCheckoutDirectory(board), boards.remote(board), branch);
  }

  private TicketId queue(BoardBaseDbo board, DreamJournal journal, DreamScope scope,
      DreamSettingsDbo policy, boolean manual, Map<String, List<String>> names) throws IOException {
    memories.requireEnabled(board);
    final EngineChoice engine = settings.loadTicketDefaults(board).suggestedInvestigationEngine()
        .filter(choice -> harnesses.find(choice.harness()).filter(Harness::enabled)
            .filter(Harness::supportsBoardMcp).isPresent())
        .orElseThrow(() -> new IllegalArgumentException(
            "Choose an enabled investigation engine with board tools."));
    final TicketDraft draft = TicketDraft.builder().type(TicketType.DREAMING)
        .title(scope.discovery().isPresent() ? "Deep Dream"
            : "Dreaming " + (manual ? "on demand" : "on schedule") + " / "
                + scope.task().orElseThrow().assignment().label)
        .text(scope.description()).priority(manual ? TicketPriority.MEDIUM : TicketPriority.LOW)
        .ready(true).branchSuffix("").designEngine(engine).implementationEngine(engine).build();
    return tickets.forBoard(board).registerDream(draft, id ->
        journal.pin(id, scope, scope.discovery().isEmpty() && policy.autoApprove(), names)).id();
  }

  void failed(BoardBaseDbo board) {
    reports.failed(board);
  }

  private boolean busy(BoardBaseDbo board) throws IOException {
    return Thread.currentThread().isInterrupted() || tickets.forBoard(board).tickets().listActive()
        .stream().anyMatch(ticket -> ticket.type() == TicketType.DREAMING
            || ticket.status() == TicketStatus.RUNNING
            && ticket.health().filter(state -> state.investigating() && !ticket.ready()).isEmpty());
  }

  public static ZonedDateTime windowStart(DreamSettingsDbo policy, ZonedDateTime now) {
    final LocalTime start = LocalTime.parse(policy.start());
    final LocalDate date = now.toLocalTime().isBefore(start)
        ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    return date.atTime(start).atZone(now.getZone());
  }
}

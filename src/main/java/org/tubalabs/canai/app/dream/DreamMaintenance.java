package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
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
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.CategoryNames;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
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
        Set.of(Kind.CATEGORY, Kind.INSTRUCTIONS, Kind.LESSON));
  }

  public synchronized TicketId runNow(BoardBaseDbo board) throws IOException {
    memories.requireEnabled(board);
    final Optional<TicketMetadata> active = tickets.forBoard(board).tickets().listActive().stream()
        .filter(ticket -> ticket.type() == TicketType.DREAMING).findFirst();
    if (active.isPresent()) {
      return active.orElseThrow().id();
    }
    final DreamJournal journal = new DreamJournal(reports.directory(board));
    reports.recover(board, journal);
    final DreamSettingsDbo policy = settings.dreaming(board);
    final DreamScope scope = planner.scope(journal, boards.sourceCheckoutDirectory(board),
        boards.boardCheckoutDirectory(board), testing(board), memories.current(board),
        Clock.systemUTC().instant(), Optional.empty());
    return queue(board, journal, scope, policy, true, Map.of());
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
    final List<DreamRunDbo> runs = journal.maintenanceRuns();
    if (!policy.open(now) || !runs.isEmpty()
        && !runs.getFirst().at().isBefore(windowStart(policy, now).toInstant()) || busy(board)) {
      return;
    }
    final Optional<DreamScope> planned = planner.plan(journal,
        boards.sourceCheckoutDirectory(board), boards.boardCheckoutDirectory(board),
        testing(board), memories.current(board), now.toInstant());
    if (planned.isEmpty()) {
      reports.succeeded(board);
      return;
    }
    if (busy(board)
        || !settings.dreaming(board).open(ZonedDateTime.now(clock))) {
      return;
    }
    final DreamScope scope = planned.orElseThrow();
    queue(board, journal, scope, policy, false, Map.of());
    reports.succeeded(board);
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
            : "Dreaming " + (manual ? "on demand" : "on schedule"))
        .text(scope.description()).priority(manual ? TicketPriority.MEDIUM : TicketPriority.LOW)
        .ready(true).branchSuffix("").designEngine(engine).implementationEngine(engine).build();
    return tickets.forBoard(board).registerDream(draft, id ->
        journal.pin(id, scope, scope.discovery().isEmpty() && policy.enabled()
            && policy.autoApprove(), names)).id();
  }

  void failed(BoardBaseDbo board) {
    reports.failed(board);
  }

  private boolean busy(BoardBaseDbo board) throws IOException {
    return Thread.currentThread().isInterrupted() || tickets.forBoard(board).tickets().listActive()
        .stream().anyMatch(ticket -> ticket.status() == TicketStatus.RUNNING
            && ticket.health().filter(state -> state.investigating() && !ticket.ready()).isEmpty());
  }

  public static ZonedDateTime windowStart(DreamSettingsDbo policy, ZonedDateTime now) {
    final LocalTime start = LocalTime.parse(policy.start());
    final LocalDate date = now.toLocalTime().isBefore(start)
        ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    return date.atTime(start).atZone(now.getZone());
  }
}

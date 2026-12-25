package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamApprovalDbo;
import org.tubalabs.canai.app.settings.DreamJobsDbo;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.usage.EntryVersionDbo;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Tag("automated-integration")
class DreamMaintenanceTest {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("app", "App", "git", null);
  private static final Clock NIGHT = Clock.fixed(Instant.parse("2026-12-21T02:30:00Z"),
      ZoneOffset.UTC);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardMemoryManager memories = mock(BoardMemoryManager.class);
  private final BoardTicketManager tickets = mock(BoardTicketManager.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final DreamEvidence git = mock(DreamEvidence.class);
  private final GitInvestigation source = mock(GitInvestigation.class);
  private final HarnessRegistry harnesses = mock(HarnessRegistry.class);
  private final DreamReports reports = new DreamReports(boards, memories, settings,
      new DreamProposals(git), tickets);
  private final DreamMaintenance job = new DreamMaintenance(boards, memories, tickets,
      settings, source, new DreamPlanner(git), reports, harnesses);

  @Test
  void disablingKnowledgePreventsAllThreeModes() throws IOException {
    when(settings.knowledgeDisabled(BOARD)).thenReturn(true);
    final BoardMemoryManager disabled = new BoardMemoryManager(boards, Optional.of(settings));
    final DreamMaintenance paused = new DreamMaintenance(boards, disabled, tickets,
        settings, source, new DreamPlanner(git), reports, harnesses);
    paused.maintain(BOARD, NIGHT);
    assertThatThrownBy(() -> paused.runNow(BOARD)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> paused.discover(BOARD, "test", java.util.Set.of()))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(tickets, source, git, harnesses);
  }

  @Test
  void runsOnlyInIdleWindowsAndRetriesFailuresAgainstTheSameEvidence(@TempDir Path root)
      throws IOException {
    final Path board = Files.createDirectory(root.resolve("board"));
    final Path checkout = Files.createDirectory(root.resolve("checkout"));
    when(boards.boardCheckoutDirectory(BOARD)).thenReturn(board);
    when(boards.sourceCheckoutDirectory(BOARD)).thenReturn(checkout);
    when(settings.dreaming(BOARD)).thenReturn(new DreamSettingsDbo("git", false,
        "02:00", "05:00", false));
    job.maintain(BOARD, NIGHT);
    when(settings.dreaming(BOARD)).thenReturn(new DreamSettingsDbo("git", true,
        "02:00", "05:00", true, new DreamApprovalDbo(true, false, false)));
    job.maintain(BOARD, Clock.offset(NIGHT, Duration.ofHours(3)));
    final TicketGitRepoStorage store = mock(TicketGitRepoStorage.class);
    final TicketService queue = mock(TicketService.class);
    when(tickets.forBoard(BOARD)).thenReturn(store);
    when(store.tickets()).thenReturn(queue);
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketMetadata running = TicketMetadata.builder()
        .id(new TicketId("CA-261220-ABC234")).version(1).title("Running")
        .priority(TicketPriority.MEDIUM).status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING))
        .suggestedDesignEngine(engine).suggestedImplementationEngine(engine)
        .branchName("").created(OffsetDateTime.now(NIGHT)).completed(Optional.empty()).build();
    when(queue.listActive()).thenReturn(List.of(running));
    job.maintain(BOARD, NIGHT);
    verifyNoInteractions(harnesses, source);
    when(queue.listActive()).thenReturn(List.of());
    when(settings.blog(BOARD)).thenReturn(new BlogSettingsDbo(BOARD.gitPath(), false, false,
        true, Optional.empty()));
    when(settings.boardOverrides(BOARD)).thenReturn(BoardSettingsDbo.builder().build());
    when(settings.loadBranches(BOARD)).thenReturn(
        new BoardBranches(Optional.of("test")));
    when(source.refresh(checkout, null, "test")).thenReturn("a".repeat(40));
    final String head = "b".repeat(40);
    final String ticket = "CA-261219-ABC234";
    when(git.head(board)).thenReturn(head);
    when(git.archives(board, "", head)).thenReturn(List.of(ticket));
    final MemoryService products = MemoryService.products(board);
    when(memories.forBoard(BOARD)).thenReturn(products);
    when(memories.suggestionsForBoard(BOARD)).thenReturn(MemorySuggestionService.open(board,
        products));
    when(memories.current(BOARD)).thenAnswer(call -> products.current());
    when(memories.lessonsForBoard(BOARD)).thenReturn(new LessonService(board, products));
    final MemoryDbo product = products.createProduct("Colors", List.of("UI"), "Use blue.");
    final DreamFinding change = new DreamFinding(Action.UPDATE, Kind.PRODUCT,
        Optional.of(product.entryId()),
        Optional.empty(), "Filters", "UI", "Keep selections", ticket,
        "Confirmed by tester", "Prevent lost work");
    final LessonService lessons = memories.lessonsForBoard(BOARD);
    final LessonDbo lesson = lessons.create("Colors", "Check contrast.", List.of("UI"),
        Optional.empty());
    final Dream reply = new Dream("Reviewed", List.of(product.entryId(), lesson.entryId()),
        List.of(ticket), List.of(change), Map.of(product.entryId(), 5, lesson.entryId(), 2));
    final Harness harness = mock(Harness.class);
    when(harnesses.find("fixture")).thenReturn(Optional.of(harness));
    when(harness.enabled()).thenReturn(true);
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(settings.loadTicketDefaults(BOARD)).thenReturn(BoardSettingsDbo.builder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final TicketId id = running.id();
    final List<TicketId> ids = new ArrayList<>(List.of(
        new TicketId("CA-261220-ABC235"), id, new TicketId("CA-261220-ABC236"),
        new TicketId("CA-261220-ABC237"), new TicketId("CA-261220-ABC238"),
        new TicketId("CA-261220-ABC239")));
    final TicketGitRepoStorage real = new TicketGitRepoStorage(board, date -> ids.removeFirst(),
        NIGHT, () -> BoardSettingsDbo.builder().build());
    when(tickets.forBoard(BOARD)).thenReturn(real);
    when(memories.revision(BOARD, products.current().revision())).thenReturn(products.current());
    job.maintain(BOARD, NIGHT);
    final TicketDbo queued = real.tickets().find(id).orElseThrow();
    assertThat(queued.type()).isEqualTo(TicketType.DREAMING);
    assertThat(queued.ready()).isTrue();
    assertThat(queued.ticketSubState()).contains(TicketStatus.RUNNING.substate().DREAMING);
    assertThat(real.tickets().listActive()).extracting(TicketMetadata::title)
        .containsExactlyInAnyOrder("Dreaming on schedule / Discover",
            "Dreaming on schedule / Clean up", "Dreaming on schedule / Organize");
    assertThat(real.tickets().listActive()).extracting(TicketMetadata::id)
        .contains(job.runNow(BOARD));
    job.maintain(BOARD, NIGHT);
    verify(source, times(1)).refresh(checkout, null, "test");
    final DreamAgent agent = new DreamAgent(boards, memories, mock(BoardPromptManager.class),
        new DreamPlanner(git), reports);
    final DreamAgent.Review review = agent.open(BOARD, id).orElseThrow();
    assertThatThrownBy(() -> review.record(new Dream("Incomplete", List.of(), List.of(),
        List.of()))).isInstanceOf(IllegalArgumentException.class);
    assertThat(reports.history(BOARD)).isEmpty();
    when(git.head(board)).thenReturn("c".repeat(40));
    final LessonDbo edited = lessons.update(lesson.entryId(), "Contrast", lesson.content(),
        lesson.categories());
    agent.open(BOARD, id).orElseThrow().record(reply);
    final KnowledgeStatistics stats = new KnowledgeStatistics(board);
    assertThat(stats.compare(EntryVersionDbo.product(product)).getFirst().generality()).contains(5);
    assertThat(stats.compare(EntryVersionDbo.lesson(edited)).getFirst().generality()).isEmpty();
    assertThat(stats.compare(EntryVersionDbo.lesson(edited)).getLast().generality()).contains(2);
    assertThat(agent.open(BOARD, id)).isEmpty();
    real.tickets().saveTicket(queued.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build());
    job.maintain(BOARD, NIGHT);
    assertThat(real.tickets().listActive()).hasSize(2);
    assertThat(reports.history(BOARD)).singleElement().satisfies(report -> {
      assertThat(report.complete()).isTrue();
      assertThat(report.reviews().getFirst().state()).isEqualTo(DreamReviewDbo.State.AUTOMATIC);
    });
    assertThat(products.find(product.entryId()).orElseThrow().memory())
        .isEqualTo("Keep selections");
    for (final TicketMetadata other : real.tickets().listActive()) {
      agent.open(BOARD, other.id()).orElseThrow().record(new Dream("No changes", reply.checked(),
          reply.tickets(), List.of(), reply.generality()));
      real.tickets().saveTicket(real.tickets().find(other.id()).orElseThrow().toBuilder()
          .status(TicketStatus.DONE).ticketSubState(Optional.empty()).ready(false).build());
    }
    assertThat(reports.history(BOARD)).hasSize(3).allMatch(DreamReports.Report::complete);
    when(memories.revision(BOARD, products.current().revision())).thenReturn(products.current());
    job.maintain(BOARD, Clock.offset(NIGHT, Duration.ofDays(1)));
    assertThat(real.tickets().listActive()).hasSize(3);
    for (final TicketMetadata other : real.tickets().listActive()) {
      agent.open(BOARD, other.id()).orElseThrow().record(new Dream("Changed lesson",
          List.of(lesson.entryId()), List.of(), List.of(), Map.of(lesson.entryId(), 2)));
      real.tickets().saveTicket(real.tickets().find(other.id()).orElseThrow().toBuilder()
          .status(TicketStatus.DONE).ticketSubState(Optional.empty()).ready(false).build());
    }
    job.maintain(BOARD, Clock.offset(NIGHT, Duration.ofDays(32)));
    assertThat(real.tickets().listActive()).isEmpty();
    when(settings.dreaming(BOARD)).thenReturn(new DreamSettingsDbo("git", true,
        "02:00", "05:00", false, null, new DreamJobsDbo(false, true, false, false)));
    ids.add(new TicketId("CA-261220-ABC23A"));
    job.maintain(BOARD, Clock.offset(NIGHT, Duration.ofDays(33)));
    assertThat(real.tickets().listActive()).extracting(TicketMetadata::title)
        .containsExactly("Dreaming on schedule / Clean up");
  }
}

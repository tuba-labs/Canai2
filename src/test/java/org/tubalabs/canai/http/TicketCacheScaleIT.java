package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketHistoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketFilter;
import org.tubalabs.canai.board.ticket.evidence.TicketHistory;
import org.tubalabs.canai.board.ticket.evidence.TicketQueries;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.IdGenerator;

/** Opt in explicitly. Creates several hundred thousand temporary files. */
@Tag("manual-integration")
class TicketCacheScaleIT extends TicketRepositoryFixture {
  private final Random random = new Random(43);

  @Test
  void measureHistory() throws Exception {
    final TicketId template = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build()).id();
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final String head = "c".repeat(40);
    final MergeRefs refs = new MergeRefs("topic", "a".repeat(40), "test", "b".repeat(40),
        Optional.empty());
    store.beginManualTest(store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs),
            Optional.of(head))));
    copies(checkout, archived(template), template, 999);
    store.reconcileArchive();
    measureLookup(id, 1000, 0);
    candidate(head, "first");
    measureLookup(id, 1000, 1);
    candidate(head, "second");
    candidate(head, "third");
    measureLookup(id, 1000, 3);
    copies(checkout, archived(template), template, 9000);
    store.reconcileArchive();
    measureLookup(id, 10000, 3);
  }

  private void candidate(String head, String tag) {
    final TicketId id = store.tickets().newDraftId();
    final ReleaseCandidate release = new ReleaseCandidate(head, "test", "deploy", tag);
    final TicketDbo draft = store.tickets().createTicket(
        TicketDraft.release(release, id, CLOCK.instant(), ENGINE, ENGINE));
    store.releases().start(id, draft.version(),
        new MergeRefs("test", head, "deploy", "b".repeat(40), Optional.of(tag)), head::equals);
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.DONE).ticketSubState(Optional.empty()).ready(false).build());
  }

  private void measureLookup(TicketId id, int unrelated, int expected) {
    final TicketGitRepoStorage display = store.display();
    assertThat(display.history().allIds()).hasSize(unrelated + expected + 1);
    for (final TicketGitRepoStorage source : List.of(store, display)) {
      final TicketGitRepoStorage observed = spy(source);
      final TicketHistoryService history = spy(source.history());
      doReturn(history).when(observed).history();
      final TicketHistory result = new TicketQueries(observed).history(id);
      assertThat(result.incompleteReleaseHistory()).isFalse();
      assertThat(result.releases()).hasSize(expected);
      verify(history, never()).allIds();
      verify(observed, never()).readConsistently(any(), any());
      final ArgumentCaptor<TicketId> reads = ArgumentCaptor.forClass(TicketId.class);
      verify(observed, times(2 + expected)).readSnapshot(reads.capture(), any());
      assertThat(reads.getAllValues()).startsWith(id).endsWith(id);
      assertThat(reads.getAllValues().subList(1, expected + 1)).containsExactlyElementsOf(
          result.releases().stream().map(TicketHistory.Release::releaseId).toList());
      System.out.printf("History %s unrelated %d memberships %d ticket snapshots %d%n",
          source == store ? "live" : "display", unrelated, expected, reads.getAllValues().size());
    }
  }

  @Test
  void measure() throws Exception {
    final Path data = Files.createDirectory(checkout.resolve("scale"));
    final TicketDraft draft = new TicketDraft("Keep board filters across a refresh",
        "Preserve the selected categories when the board refreshes. ".repeat(22),
        TicketPriority.MEDIUM, false, ENGINE, ENGINE);
    final TicketDbo item = store.register(draft, List.of("Workflow"),
        List.of("Keep filters", "Respect the URL"), List.of(), "author");
    final TicketId id = item.id();
    store.comments().add(id, "reviewer", "Confirmed on desktop and mobile. ".repeat(9));
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, "Check ticket changes and verify on the board. ".repeat(470), Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "Verified on the board. ".repeat(130), request.timestamp(), Optional.of(ENGINE),
        Optional.empty(), Optional.empty()));
    copies(data, active(id), id, 300);
    final TicketDbo testing = store.tickets().saveTicket(item.toBuilder()
        .status(TicketStatus.TEST).build());
    store.testResponses().approveUnanswered(id, 1, "tester");
    store.tickets().saveTicket(testing.toBuilder().status(TicketStatus.DONE).build());
    final int count = Integer.getInteger("archive.count", 10000);
    copies(data, archived(id), id, count);
    final BoardCardCache cards = new BoardCardCache(mock(ModelPricingService.class));
    // Load the mock types before sampling so their generation is outside the measured delta.
    new BoardPollMeasurement(store, cards);
    final long before = heap();
    final long start = System.nanoTime();
    final TicketGitRepoStorage repo = new TicketGitRepoStorage(data, new IdGenerator(), CLOCK,
        () -> DEFAULTS);
    if (repo.display().activeRevisions().isEmpty()) {
      throw new AssertionError(repo.problems().stream().limit(2).toList());
    }
    assertThat(cards.active(repo.display())).hasSize(300);
    System.out.println("Active cold ms " + elapsed(start));
    assertThat(repo.historyLoaded()).isFalse();
    final BoardPollMeasurement board = new BoardPollMeasurement(repo, cards);
    // Hold off archive initialization until 200 active polls have completed.
    board.measure();
    final long active = heap();
    board.during("Load history", repo::reconcileArchive);
    final long archive = heap();
    System.out.printf("Used heap bytes baseline %d active %d both %d delta %d%n",
        before, active, archive, archive - before);
    assertThat(repo.display().history().allIds()).hasSize(count + 300);
    assertThat(repo.display().history().listArchived(java.time.YearMonth.of(2026, 11)))
        .hasSize(count);
    board.during("Active reconciliation", repo::reconcileActive);
    board.during("Archive reconciliation", repo::reconcileArchive);
    board.during("Search", () -> assertThat(new TicketSearch(repo.display()).search(
        new TicketFilter(Optional.of("absent"), Optional.empty(), Optional.empty()),
        Optional.empty(), 50).unavailable()).isZero());
    board.measure();
  }

  private void copies(Path data, Path source, TicketId original, int count) throws Exception {
    final Map<Path, String> template = new HashMap<>();
    try (final Stream<Path> paths = Files.walk(source)) {
      for (final Path file : paths.filter(Files::isRegularFile).toList()) {
        template.put(source.relativize(file), Files.readString(file));
      }
    }
    System.out.printf("Creating %d x %d files, %d chars per ticket%n", count, template.size(),
        template.values().stream().mapToInt(String::length).sum());
    final Path relative = checkout.relativize(source.getParent());
    final Path parent = Files.createDirectories(data.resolve(relative));
    final String category = TicketMemoryIds.category(original, "Workflow").toString();
    final List<Future<?>> tasks = new ArrayList<>();
    try (final ExecutorService pool = Executors.newFixedThreadPool(4)) {
      for (int i = 0; i < count; i++) {
        final TicketId id = TicketId.generate(CLOCK.instant(), random);
        tasks.add(pool.submit(() -> {
          final Path dir = Files.createDirectory(parent.resolve(id.value()));
          final String link = TicketMemoryIds.category(id, "Workflow").toString();
          for (final Map.Entry<Path, String> entry : template.entrySet()) {
            final Path file = dir.resolve(entry.getKey().toString().replace(category, link));
            if (!Files.isDirectory(file.getParent())) {
              Files.createDirectories(file.getParent());
            }
            Files.writeString(file, entry.getValue().replace(original.value(), id.value())
                .replace(category, link));
          }
          return null;
        }));
      }
      for (final Future<?> task : tasks) {
        task.get();
      }
    }
  }

  private static long heap() throws InterruptedException {
    System.gc();
    Thread.sleep(300);
    return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
  }

  private static long elapsed(long start) {
    return (System.nanoTime() - start) / 1000000;
  }
}

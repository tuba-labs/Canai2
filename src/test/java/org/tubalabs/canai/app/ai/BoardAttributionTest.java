package org.tubalabs.canai.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.app.usage.UsageCollector;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.app.usage.UsageReport;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class BoardAttributionTest {
  private final BoardBaseDbo board = new BoardBaseDbo("one", "One", "remote", "secret-key");
  private final EngineChoice engine = new EngineChoice("fake", null, null);
  private final Harness harness = mock(Harness.class);
  private final TicketId ticket = new TicketId("CA-261220-ABC234");

  @Test
  void isolatesWorkAcrossEntryPointsAndOmitsBodies(@TempDir Path root) throws IOException {
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .readOnlyParallelism(Optional.of(2)).build());
    final UsageHistory history = new UsageHistory(new CanaiRuntimeDirectory("", root.toString()));
    final ObjectProvider<BoardTicketManager> provider = mock(ObjectProvider.class);
    final BoardTicketManager manager = mock(BoardTicketManager.class);
    when(provider.getObject()).thenReturn(manager);
    final TicketGitRepoStorage store = mock(TicketGitRepoStorage.class,
        org.mockito.Mockito.RETURNS_DEEP_STUBS);
    when(manager.forBoard(board)).thenReturn(store);
    when(store.readSnapshot(any(), any())).thenReturn(List.of());
    final UsageCollector collector = new UsageCollector(history, mock(ModelPricingService.class),
        provider);
    final HarnessRunManager runs = new HarnessRunManager(settings, Optional.empty(),
        new HarnessActivity(), Optional.of(collector));
    final HarnessRequest request = new HarnessRequest(engine, "secret-prompt", root, root);
    final HarnessRun run = mock(HarnessRun.class);
    when(harness.start(any())).thenReturn(run);
    when(harness.runTimeout()).thenReturn(Duration.ofSeconds(5));
    when(harness.supportsCompaction()).thenReturn(true);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(new HarnessResult(
        "secret-response", Optional.empty(), Optional.of(TokenUsage.ZERO))));
    runs.start(harness, request);
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.DREAMING,
        PromptType.MAINTENANCE_VERIFY)) {
      final TicketPromptRequestDbo exchange = new TicketPromptRequestDbo(ticket, UUID.randomUUID(),
          type, "secret-prompt", engine, OffsetDateTime.now(), Optional.empty());
      runs.start(harness, request, board, exchange, harness.runTimeout());
      runs.attach(board, exchange, () -> run);
    }
    // A cancelled worker can deliver its last measurements while interrupted.
    Thread.currentThread().interrupt();
    try {
      collector.observe(board, Attempt.interactive(board.id(), UUID.randomUUID(), engine,
          "Stopped", List.of()), request.counters(), () -> run);
    } finally {
      assertThat(Thread.interrupted()).isTrue();
    }
    runs.isolated(harness, request, board, PromptType.FACT_REWRITE);
    runs.isolated(harness, request, board, PromptType.CATEGORY_DISCOVERY);
    runs.converse(board, harness, request, () -> {});
    runs.converse(board, harness, request, () -> {}, ignored -> {}, Optional.empty(),
        new Attempt(board.id(), UUID.randomUUID(), System.currentTimeMillis(), engine,
            "Ask AI", Optional.of(ticket), List.of()));
    runs.converse(board, harness, HarnessRequest.compact(engine, root, root, ignored -> {},
        UUID.randomUUID()), () -> {}, ignored -> {}, Optional.empty(),
        Attempt.interactive(board.id(), UUID.randomUUID(), engine, "INVESTIGATION_COMPACTION",
            List.of("UI")));
    final TicketPromptRequestDbo draft = new TicketPromptRequestDbo(ticket, UUID.randomUUID(),
        PromptType.TICKET_REWRITE, "secret-prompt", engine, OffsetDateTime.now(), Optional.empty());
    runs.start(harness, request, board, draft, harness.runTimeout(), Optional.empty(),
        Attempt.interactive(board.id(), draft.id(), engine, "TICKET_REWRITE", List.of("UI")));
    history.independent("two", "get_ticket", Instant.now(), true);
    final long now = System.currentTimeMillis();
    final UsageReport report = history.report("one", now - 60000, now + 1, Map.of());
    assertThat(report.totals.attempts).isEqualTo(10);
    assertThat(report.dreaming()).hasSize(1);
    assertThat(report.totals.samples).isEqualTo(10);
    assertThat(report.totals.tools).isEmpty();
    assertThat(report.groups.get("Work type")).hasSize(10);
    assertThat(report.groups.get("Category").get("UI").attempts).isEqualTo(2);
    assertThat(history.report("two", now - 60000, now + 1, Map.of()).totals.attempts).isZero();
    assertThat(history.report("two", now - 60000, now + 1, Map.of()).totals.internal)
        .containsEntry("get_ticket", 1L);
    try (final Stream<Path> paths = Files.walk(root)) {
      for (final Path path : paths.filter(Files::isRegularFile).toList()) {
        assertThat(Files.readString(path)).doesNotContain("secret-", root.toString());
      }
    }
  }
}

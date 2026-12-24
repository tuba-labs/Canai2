package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.app.usage.Attempt.Outcome;
import org.tubalabs.canai.app.usage.UsageCollector;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.app.usage.UsageTotals;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

@Tag("automated-integration")
class CodexAccountingTest {
  @ParameterizedTest
  @EnumSource(Outcome.class)
  void deferredReviewRecordsTheReconciledCompletionOnce(Outcome outcome, @TempDir Path home) {
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final BoardBaseDbo board = new BoardBaseDbo("board", "Board", "git", null);
    final CompletableFuture<Outcome> validation = new CompletableFuture<>();
    final Attempt attempt = Attempt.interactive(board.id(), UUID.randomUUID(), engine,
        "COMPATIBILITY", List.of()).toBuilder().validation(Optional.of(validation)).build();
    final RunCounters counters = new RunCounters();
    counters.sample(attempt.start(), new TokenUsage(100, OptionalLong.empty(), 10));
    final TokenUsage completion = new TokenUsage(150, OptionalLong.of(80), 20);
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(
        new HarnessResult("review", Optional.of(engine), Optional.of(completion))));
    final UsageHistory history = new UsageHistory(new CanaiRuntimeDirectory("", home.toString()));
    final UsageCollector collector = new UsageCollector(history, mock(ModelPricingService.class),
        new ObjectProvider<>() {});
    collector.observe(board, attempt, counters, () -> run);
    final long end = System.currentTimeMillis() + 1;
    assertThat(history.report(board.id(), attempt.start(), end, Map.of()).totals.attempts).isZero();

    validation.complete(outcome);
    final UsageTotals totals = history.report(board.id(), attempt.start(), end, Map.of()).totals;
    assertThat(totals.attempts).isOne();
    assertThat(totals.failed).isEqualTo(outcome == Outcome.REJECTED ? 1 : 0);
    assertThat(totals.interrupted).isEqualTo(outcome == Outcome.INTERRUPTED ? 1 : 0);
    assertThat(totals.samples).isOne();
    assertThat(totals.completionOnly).isOne();
    assertThat(totals.input).isEqualTo(150);
    assertThat(totals.cached).isEqualTo(80);
    assertThat(totals.output).isEqualTo(20);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void savedAttemptDashboardAndEstimatesAgreeAfterPartialStreaming(boolean cacheReset,
      @TempDir Path home) throws Exception {
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final BoardBaseDbo board = new BoardBaseDbo("board", "Board", "git", null);
    final Attempt attempt = Attempt.interactive(board.id(), UUID.randomUUID(), engine,
        "INVESTIGATION", List.of());
    final RunCounters counters = new RunCounters();
    final CodexTurnUsage turn = new CodexTurnUsage(true);
    final ObjectMapper json = new ObjectMapper();
    turn.resume(json.readTree("""
        {"total":{"inputTokens":5000,"cachedInputTokens":4000,"outputTokens":800}}
        """));
    turn.observe(total -> counters.sample(attempt.start(), total));
    turn.update(json.readTree("""
        {"total":{"inputTokens":5100,"cachedInputTokens":4050,"outputTokens":815}}
        """));
    turn.observe(ignored -> {});
    turn.update(json.readTree("""
        {"total":{"inputTokens":5150,"cachedInputTokens":%d,"outputTokens":820}}
        """.formatted(cacheReset ? 4020 : 4080)));
    final HarnessResult result = new HarnessResult("{\"answer\":\"Done\"}", Optional.of(engine),
        turn.usage(), Optional.of(UUID.randomUUID()));
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(result));
    final ModelPricingService pricing = mock(ModelPricingService.class);
    when(pricing.cost("codex", "")).thenReturn(Optional.of(
        TokenCost.perMillion(BigDecimal.TWO, BigDecimal.ONE, BigDecimal.TEN)));
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", home.toString());
    final UsageHistory history = new UsageHistory(runtime);
    final UsageCollector collector = new UsageCollector(history, pricing,
        new ObjectProvider<>() {});
    collector.observe(board, attempt, counters, () -> run);

    final InvestigationStore store = new InvestigationStore(home);
    final UUID id = store.create("Offline").id();
    final TurnDbo message = store.begin(store.read(id), TurnDbo.Kind.CHAT, "Check", List.of(),
        Optional.of(engine));
    store.exchanges().record(message, result);
    store.exchanges().finish(message, ExchangeDbo.Status.COMPLETED, result.threadId(),
        Optional.empty());
    final ExchangeDbo saved = new InvestigationStore(home).read(id).lastAnswer().orElseThrow();
    final OptionalLong cache = cacheReset ? OptionalLong.empty() : OptionalLong.of(80);
    assertThat(saved.usage()).contains(new TokenUsage(150, cache, 20));
    final long end = System.currentTimeMillis() + 1;
    final UsageHistory reopened = new UsageHistory(runtime);
    final UsageTotals totals = reopened.report(board.id(), attempt.start(), end, Map.of()).totals;
    assertThat(totals.samples).isEqualTo(2);
    assertThat(totals.completionOnly).isZero();
    assertThat(totals.input).isEqualTo(150);
    assertThat(totals.knownCache).isEqualTo(cacheReset ? 0 : 2);
    assertThat(totals.cached).isEqualTo(cache.orElse(0));
    assertThat(totals.output).isEqualTo(20);
    assertThat(totals.usd).isEqualByComparingTo(cacheReset ? "0.000500" : "0.000420");
    final TicketCostEstimator estimator = new TicketCostEstimator(pricing);
    assertThat(estimator.charges(saved.engine(), saved.usage()).orElseThrow().total())
        .isEqualByComparingTo(totals.usd);
    assertThat(estimator.estimate(engine, saved.engine(), saved.usage().orElseThrow())
        .orElseThrow().usd()).isEqualTo(totals.usd.toPlainString());
  }
}

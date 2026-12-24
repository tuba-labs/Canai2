package org.tubalabs.canai.app.usage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.agent.AgentObservation;
import org.tubalabs.canai.app.agent.RunDetached;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.usage.Attempt.Outcome;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.RunUsage.Sample;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;

@Component
@RequiredArgsConstructor
public final class UsageCollector {
  private final UsageHistory history;
  private final ModelPricingService pricing;
  private final ObjectProvider<BoardTicketManager> tickets;

  public HarnessRun observe(BoardBaseDbo board, Attempt attempt, RunCounters counters,
      Supplier<HarnessRun> launch) {
    final Attempt selected = selection(board, attempt);
    final HarnessRun run;
    try {
      run = launch.get();
    } catch (final AgentException failure) {
      save(selected, null, counters, null);
      throw failure;
    }
    run.completion().whenComplete((reply, failure) -> {
      if (!(failure instanceof RunDetached)
          && (!(failure instanceof InterruptedException) || selected.validation().isPresent())) {
        save(selected, run, counters, reply);
      }
    });
    return run;
  }

  private Attempt selection(BoardBaseDbo board, Attempt attempt) {
    if (attempt.ticket().isEmpty()) {
      return attempt;
    }
    try {
      final TicketId id = attempt.ticket().orElseThrow();
      final TicketGitRepoStorage store = tickets.getObject().forBoard(board);
      if (store.isYolo(id)) {
        return attempt.toBuilder().board(board.id()).work("Private work")
            .ticket(Optional.empty()).categories(List.of()).build();
      }
      final List<String> categories = store.readSnapshot(id, () -> store.categories().list(id)
          .stream().map(link -> link.categoryId()).toList());
      return attempt.toBuilder().board(board.id()).categories(categories).build();
    } catch (final IOException | RuntimeException unavailable) {
      history.missed(attempt.board());
      return attempt.toBuilder().board(board.id()).ticket(Optional.empty())
          .categories(List.of()).build();
    }
  }

  private void save(Attempt attempt, HarnessRun run, RunCounters counters, HarnessResult result) {
    final boolean interrupted = Thread.interrupted();
    try {
      final AgentObservation remote = run instanceof AgentObservation agent ? agent : null;
      final long end = remote == null ? System.currentTimeMillis()
          : remote.finished().toEpochMilli();
      final RunUsage live = remote == null ? counters.snapshot() : remote.usage();
      final Optional<HarnessResult> reply = Optional.ofNullable(result);
      final Optional<EngineChoice> actual = reply.flatMap(HarnessResult::usedEngine);
      final Optional<RunTiming> timing = Optional.ofNullable(run).flatMap(RunMeasurement::read)
          .map(RunMeasurement::timing);
      final EngineChoice engine = engine(attempt.engine(), actual.orElse(attempt.engine()));
      final RunUsage usage = finish(live, end, reply.flatMap(HarnessResult::usage));
      final boolean restricted = "Private work".equals(attempt.work());
      final UsageDbo item = UsageDbo.builder().id(attempt.id()).start(attempt.start()).end(end)
          .kind(UsageDbo.Kind.ATTEMPT).ticket(attempt.ticket().map(TicketId::value).orElse(null))
          .dimensions(Dimensions.of(attempt.categories(), engine, attempt.work()))
          .session(restricted ? null : reply.flatMap(HarnessResult::threadId).orElse(null))
          .elapsed(timing.map(RunTiming::elapsedMs).orElse(null)).failed(result == null)
          .resource(timing.filter(t -> t.resourceWaitMs().isPresent())
              .map(t -> t.resourceWaitMs().getAsLong()).orElse(null))
          .rates(new TicketCostEstimator(pricing)
              .estimate(attempt.engine(), actual, TokenUsage.ZERO)
              .map(PromptPricing::rates).orElse(null))
          .incremental(!live.samples().isEmpty()).usage(usage).build();
      attempt.validation().ifPresentOrElse(
          validation -> validation.thenAccept(outcome -> record(attempt.board(), item, outcome)),
          () -> history.record(attempt.board(), item));
    } catch (final RuntimeException unavailable) {
      history.missed(attempt.board());
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private void record(String board, UsageDbo item, Outcome outcome) {
    final boolean interrupted = Thread.interrupted();
    try {
      history.record(board, item.toBuilder().interrupted(outcome == Outcome.INTERRUPTED)
          .failed(outcome == Outcome.REJECTED || item.failed() && outcome != Outcome.INTERRUPTED)
          .build());
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private static EngineChoice engine(EngineChoice requested, EngineChoice actual) {
    return new EngineChoice(actual.harness() == null ? requested.harness() : actual.harness(),
        actual.mode() == null ? requested.mode() : actual.mode(),
        actual.effort() == null ? requested.effort() : actual.effort());
  }

  static RunUsage finish(RunUsage live, long end, Optional<TokenUsage> completion) {
    final List<Sample> samples = new ArrayList<>(live.samples());
    Optional<TokenUsage> remaining = completion;
    for (final Sample sample : samples) {
      remaining = remaining.flatMap(total -> total.since(sample.tokens()));
    }
    remaining.filter(delta -> samples.isEmpty() || delta.inputTokens() + delta.outputTokens() > 0)
        .ifPresent(delta -> samples.add(new Sample(end, delta)));
    return new RunUsage(samples, live.tools(), live.internal(), live.skills(), live.toolFailures());
  }
}

package org.tubalabs.canai.integration.ai;

import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class ControlledHarness implements Harness {
  private final EngineChoice engine;
  private final Queue<Run> planned = new ConcurrentLinkedQueue<>();
  private final List<HarnessRequest> calls = new CopyOnWriteArrayList<>();

  public Run expectRun() {
    final Run run = new Run();
    planned.add(run);
    return run;
  }

  public List<HarnessRequest> calls() {
    return List.copyOf(calls);
  }

  @Override
  public HarnessRun start(HarnessRequest request) {
    calls.add(request);
    final Run run = planned.poll();
    if (run == null || !request.choice().equals(engine)) {
      throw new AssertionError("Unexpected harness start for " + request.choice());
    }
    return run;
  }

  @Override
  public String id() {
    return engine.harness();
  }

  @Override
  public String name() {
    return id();
  }

  @Override
  public boolean enabled() {
    return true;
  }

  @Override
  public List<EngineChoice> supportedChoices() {
    return List.of(engine);
  }

  @Override
  public Optional<TokenCost> cost(EngineChoice choice) {
    return Optional.empty();
  }

  @Override
  public boolean synAck() {
    throw new AssertionError("Unexpected harness probe");
  }

  /** Cancellation requests and actual exit are independently observable. */
  public static final class Run implements HarnessRun {
    private final CompletableFuture<HarnessResult> result = new CompletableFuture<>();
    private volatile boolean cancelled;

    @Override
    public CompletableFuture<HarnessResult> completion() {
      return result;
    }

    @Override
    public void cancel() {
      cancelled = true;
    }

    public boolean cancellationRequested() {
      return cancelled;
    }

    public void reply(String text) {
      if (!result.complete(new HarnessResult(text, Optional.empty(), Optional.empty()))) {
        throw new AssertionError("Run already completed");
      }
    }

    public void fail(AgentException failure) {
      if (!result.completeExceptionally(failure)) {
        throw new AssertionError("Run already completed");
      }
    }
  }
}

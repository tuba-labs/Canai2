package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ForkUnavailableException;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTelemetry;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

@Slf4j
final class CodexServerRun implements HarnessRun {
  private final boolean interactive;
  private final CodexTiming timing;
  private final Process process;
  private final CodexServer server;
  private final CodexTurnUsage usage;
  private final CompletionStage<HarnessResult> completion;
  private volatile HarnessRun fallback;
  private final CodexProgress progress;
  private volatile RunMeasurement measured;
  private CompletableFuture<Void> exit;
  private volatile boolean cancelled;

  @FunctionalInterface
  interface Exec {
    HarnessRun start() throws IOException;
  }

  CodexServerRun(Process process, CodexRunFiles files, ObjectMapper json, HarnessRequest request,
      CodexTiming timing, Optional<CodexTelemetry> telemetry, Optional<CodexMedia> media,
      CodexTurnUsage usage, Exec exec) {
    interactive = request.interactiveMcp();
    this.timing = timing;
    this.process = process;
    this.usage = usage;
    progress = new CodexProgress(request.progress(), timing);
    server = new CodexServer(process, json, request, usage, media, progress);
    completion = CompletableFuture.supplyAsync(() -> execute(files, exec),
        Thread::startVirtualThread)
        .whenComplete((result, failure) -> {
          telemetry.ifPresent(CodexTelemetry::close);
          measured = timing.measure(timing.elapsedMs(), failure != null);
        })
        .minimalCompletionStage();
  }

  @Override
  public Optional<Instant> firstModelRequest() {
    final HarnessRun run = fallback;
    return run == null ? timing.firstModelRequest() : run.firstModelRequest();
  }

  @Override
  public CompletionStage<HarnessResult> completion() {
    return completion;
  }

  @Override
  public Optional<RunTiming> timing() {
    return measurement().map(RunMeasurement::timing);
  }

  @Override
  public Optional<RunMeasurement> measurement() {
    final HarnessRun run = fallback;
    if (run != null) {
      return run.measurement();
    }
    final RunMeasurement result = measured;
    return Optional.of(result == null ? timing.measure(timing.elapsedMs(), true) : result);
  }

  @Override
  public OptionalInt progress() {
    final HarnessRun run = fallback;
    return run == null ? progress.latest() : run.progress();
  }

  @Override
  public Optional<LiveActivity> activity() {
    final HarnessRun run = fallback;
    return run == null ? timing.current() : run.activity();
  }

  @Override
  public void onUsage(Consumer<TokenUsage> observer) {
    usage.observe(observer);
  }

  @Override
  public Optional<ProcessHandle> process() {
    final HarnessRun run = fallback;
    return run == null ? Optional.of(process.toHandle()) : run.process();
  }

  private HarnessResult execute(CodexRunFiles files, Exec exec) {
    try {
      final Optional<HarnessResult> result = exchange(files);
      if (result.isPresent()) {
        // Chat responses may contain temporary bearer links. Only the room saves a safe copy.
        if (!interactive) {
          Files.writeString(files.response(), result.get().response(),
              StandardOpenOption.CREATE_NEW);
        }
        return result.get();
      }
      synchronized (this) {
        if (cancelled) {
          throw new CancellationException();
        }
        fallback = exec.start();
      }
      return fallback.completion().toCompletableFuture().join();
    } catch (final ForkUnavailableException e) {
      throw e;
    } catch (final IOException | RuntimeException e) {
      throw new AgentException("Codex app server run failed. See " + files.directory(), e);
    }
  }

  private Optional<HarnessResult> exchange(CodexRunFiles files) throws IOException {
    try {
      try (final BufferedWriter events = Files.newBufferedWriter(files.stdout())) {
        return server.run(events);
      } finally {
        shutdown();
      }
    } catch (final IOException e) {
      // Older CLIs can reject the app-server command before speaking JSON-RPC.
      if (!server.submitted() && process.exitValue() == 2) {
        final String error = Files.readString(files.stderr());
        if (error.contains("unrecognized subcommand 'app-server'")
            || error.contains("unexpected argument '--listen'")) {
          return Optional.empty();
        }
      }
      throw e;
    }
  }

  @Override
  public synchronized void cancel() {
    if (fallback != null) {
      fallback.cancel();
    } else if (!cancelled) {
      cancelled = true;
      server.cancel();
      deadline();
    }
  }

  private synchronized CompletableFuture<Void> deadline() {
    if (exit == null) {
      exit = CompletableFuture.runAsync(this::awaitExit, Thread::startVirtualThread);
    }
    return exit;
  }

  private void shutdown() {
    try {
      process.getOutputStream().close();
    } catch (final IOException e) {
      log.debug("Could not close Codex input", e);
    }
    deadline().join();
    if (cancelled) {
      throw new CancellationException("Codex run cancelled");
    }
  }

  private void awaitExit() {
    try {
      if (!process.waitFor(1500, TimeUnit.MILLISECONDS)) {
        CodexRun.stopProcessTree(process.toHandle());
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      CodexRun.stopProcessTree(process.toHandle());
    } finally {
      process.onExit().join();
    }
  }
}

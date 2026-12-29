package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.AgentExitException;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTelemetry;
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;
import org.tubalabs.canai.integration.ai.codex.windows.WindowsProcess;

final class CodexRun implements HarnessRun {
  private final Process process;
  private final ProcessHandle child;
  private final CodexProgress progress;
  private final CompletionStage<HarnessResult> completion;
  private final CodexTiming timing;
  private volatile RunMeasurement measured;
  private CompletableFuture<Void> stopping;

  CodexRun(Process process, CodexRunFiles files, ObjectMapper json, CodexTiming timing,
      Optional<CodexTelemetry> telemetry, HarnessRequest request, CodexUsage usage) {
    this.timing = timing;
    this.process = process;
    child = process.toHandle();
    progress = new CodexProgress(request.progress());
    final CodexOutput output = new CodexOutput(json, timing, progress, request.counters(), usage);
    final CompletableFuture<Void> log = CompletableFuture.runAsync(
        () -> output.capture(process.getInputStream(), files.stdout()), Thread::startVirtualThread);
    completion = process.onExit()
        .thenApplyAsync(exited -> {
          final long elapsed = timing.elapsedMs();
          telemetry.ifPresent(CodexTelemetry::close);
          try {
            log.join();
          } finally {
            measured = timing.measure(elapsed, exited.exitValue() != 0);
          }
          return finish(exited.exitValue(), files, usage);
        }, Thread::startVirtualThread)
        .minimalCompletionStage();
  }

  @Override
  public CompletionStage<HarnessResult> completion() {
    return completion;
  }

  @Override
  public OptionalInt progress() {
    return child.isAlive() ? progress.latest() : OptionalInt.empty();
  }

  @Override
  public Optional<Instant> firstModelRequest() {
    return timing.firstModelRequest();
  }

  @Override
  public Optional<RunTiming> timing() {
    return measurement().map(RunMeasurement::timing);
  }

  @Override
  public Optional<RunMeasurement> measurement() {
    final RunMeasurement result = measured;
    return Optional.of(result == null ? timing.measure(timing.elapsedMs(), true) : result);
  }

  @Override
  public Optional<LiveActivity> activity() {
    return child.isAlive() ? timing.current() : Optional.empty();
  }

  @Override
  public Optional<ProcessHandle> process() {
    return Optional.of(child);
  }

  @Override
  public synchronized void cancel() {
    if (stopping == null && child.isAlive()) {
      stopping = CompletableFuture.runAsync(() -> stop(process),
          Thread::startVirtualThread);
    }
  }

  private HarnessResult finish(int exitCode, CodexRunFiles files, CodexUsage usage) {
    final CompletableFuture<Void> stop;
    synchronized (this) {
      stop = stopping;
    }
    if (stop != null) {
      stop.join();
      throw new CancellationException("Codex run cancelled");
    }
    if (exitCode != 0) {
      throw new AgentExitException(exitCode,
          "Codex exited with code " + exitCode + ". See " + files.stderr());
    }
    try {
      return new HarnessResult(Files.readString(files.response()), Optional.empty(),
          usage.result(progress.thread()), progress.thread());
    } catch (final IOException e) {
      throw new AgentException("Could not read the final Codex response at " + files.response(), e);
    }
  }

  static void stop(Process process) {
    if (process instanceof WindowsProcess) {
      process.destroyForcibly();
      return;
    }
    final ProcessHandle child = process.toHandle();
    try {
      try {
        final List<ProcessHandle> descendants = child.descendants().toList();
        descendants.reversed().forEach(ProcessHandle::destroyForcibly);
        final CompletableFuture<?>[] exits = descendants.stream()
            .map(ProcessHandle::onExit)
            .toArray(CompletableFuture<?>[]::new);
        CompletableFuture.allOf(exits).orTimeout(5, TimeUnit.SECONDS).join();
      } finally {
        child.destroyForcibly();
      }
    } catch (final RuntimeException e) {
      throw new AgentException("Could not stop the Codex process tree", e);
    }
  }
}

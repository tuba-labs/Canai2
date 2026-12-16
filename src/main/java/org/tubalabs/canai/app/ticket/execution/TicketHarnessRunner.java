package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class TicketHarnessRunner {
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final BoardBaseService boards;
  private final TicketProgress progress;
  private final Set<CompletableFuture<?>> stopping = ConcurrentHashMap.newKeySet();

  public PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Consumer<TicketPromptResponseDbo> record, Consumer<HarnessProgress> updates)
      throws IOException {
    return run(board, prompt, request, access, boards.checkoutDirectory(board), record,
        (process, timeout) -> {}, updates);
  }

  PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Path workspace, Consumer<TicketPromptResponseDbo> record,
      BiConsumer<ProcessHandle, Duration> track) {
    return run(board, prompt, request, access, workspace, record, track, update -> {});
  }

  private PromptReply run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Access access, Path workspace, Consumer<TicketPromptResponseDbo> record,
      BiConsumer<ProcessHandle, Duration> track, Consumer<HarnessProgress> updates) {
    final Path directory = runtime.path().resolve("runs").resolve(board.id())
        .resolve(request.ticketId().value()).resolve(request.id().toString());
    final HarnessResult result;
    Optional<RunTiming> timing = Optional.empty();
    try {
      final Harness harness = harnesses.find(request.requestedEngine().harness())
          .filter(Harness::enabled)
          .filter(candidate -> access != Access.REPOSITORY_CLEANUP
              || candidate.supportsRepositoryCleanup())
          .orElseThrow(() -> new AgentException("The requested harness is unavailable."));
      final Duration timeout = harness.runTimeout();
      final HarnessRun run = harness.start(new HarnessRequest(request.requestedEngine(),
          request.message(), workspace, directory, access, updates));
      try {
        progress.start(board.id(), request, run);
        run.process().ifPresent(process -> track.accept(process, timeout));
        result = await(run, timeout);
      } catch (final RuntimeException e) {
        cancel(run);
        throw e;
      } finally {
        progress.stop(board.id(), request, run);
        timing = run.timing();
      }
    } catch (final AgentException e) {
      if (!Thread.currentThread().isInterrupted()) {
        record.accept(failed(request, e.getCause() instanceof TimeoutException
            ? e.getMessage() : "Ticket execution failed. See the harness run log.")
            .toBuilder().timing(timing).build());
      }
      throw e;
    }
    record.accept(new TicketPromptResponseDbo(request.ticketId(), request.id(), true,
        result.response(), OffsetDateTime.now(ZoneOffset.UTC), result.usedEngine(), result.usage(),
        Optional.empty(), timing));
    return prompt.validateReply(result.response());
  }

  private void cancel(HarnessRun run) {
    // A timed-out caller can finish before Codex has shut down its process tree.
    final CompletableFuture<?> stopped = run.completion().toCompletableFuture();
    stopping.add(stopped);
    stopped.whenComplete((result, failure) -> stopping.remove(stopped));
    run.cancel();
  }

  void awaitCancellations() {
    CompletableFuture.allOf(stopping.toArray(CompletableFuture<?>[]::new))
        .handle((result, failure) -> null).join();
  }

  static TicketPromptResponseDbo failed(TicketPromptRequestDbo request, String message) {
    return new TicketPromptResponseDbo(request.ticketId(), request.id(), false, message,
        OffsetDateTime.now(ZoneOffset.UTC), Optional.empty(), Optional.empty(), Optional.empty());
  }

  private static HarnessResult await(HarnessRun run, Duration timeout) {
    try {
      return run.completion().toCompletableFuture().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AgentException("Ticket execution interrupted.", e);
    } catch (final ExecutionException | CancellationException e) {
      throw new AgentException("Ticket execution failed.", e);
    } catch (final TimeoutException e) {
      throw new AgentException("The harness timed out after " + timeout.toSeconds() + " seconds.", e);
    }
  }
}

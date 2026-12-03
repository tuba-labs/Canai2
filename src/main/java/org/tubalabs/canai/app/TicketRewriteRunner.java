package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

@Component
@RequiredArgsConstructor
class TicketRewriteRunner {
  private final HarnessRegistry harnesses;
  private final CanaiRuntimeDirectory runtime;
  private final BoardBaseStore boards;

  PromptReply.Rewrite run(BoardBaseDbo board, RenderedPrompt prompt, TicketPromptRequestDbo request,
      Consumer<TicketPromptResponseDbo> record) throws IOException {
    final Path directory = runtime.path().resolve("runs").resolve(board.id())
        .resolve(request.ticketId().value()).resolve(request.id().toString());
    final HarnessResult result;
    try {
      final Harness harness = harnesses.find(request.requestedEngine().harness())
          .filter(Harness::enabled)
          .orElseThrow(() -> new AgentException("Design engine unavailable."));
      result = await(harness.start(new HarnessRequest(request.requestedEngine(), request.message(),
          boards.checkoutDirectory(board), directory)));
    } catch (final AgentException | IOException e) {
      record.accept(new TicketPromptResponseDbo(request.ticketId(), request.id(), false,
          "Ticket rewrite execution failed.", OffsetDateTime.now(ZoneOffset.UTC),
          Optional.empty(), Optional.empty(), Optional.empty()));
      throw e;
    }
    record.accept(new TicketPromptResponseDbo(request.ticketId(), request.id(), true,
        result.response(), OffsetDateTime.now(ZoneOffset.UTC), result.usedEngine(), result.usage(),
        Optional.empty()));
    return (PromptReply.Rewrite) prompt.validateReply(result.response());
  }

  private static HarnessResult await(HarnessRun run) {
    try {
      return run.completion().toCompletableFuture().get();
    } catch (final InterruptedException e) {
      run.cancel();
      Thread.currentThread().interrupt();
      throw new AgentException("Ticket rewrite interrupted.", e);
    } catch (final ExecutionException | CancellationException e) {
      throw new AgentException("Ticket rewrite execution failed.", e);
    }
  }
}

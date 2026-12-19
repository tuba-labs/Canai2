package org.tubalabs.canai.app.ticket.advice;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.advice.BlockerPrompt.Request;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.advice.BlockerMessages;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Answer;

@Slf4j
@RequiredArgsConstructor
final class AdviceRun {
  private final BlockerMessages messages;
  private final BlockerMessageDbo saved;
  private final Request request;
  private final HarnessRunManager runs;
  private final AdviceThreads threads;
  private volatile HarnessProgress progress;
  private volatile HarnessRun run;

  HarnessProgress progress() {
    final HarnessRun current = run;
    final HarnessProgress latest = progress;
    if (current == null) {
      return latest == null
          ? new HarnessProgress(OptionalInt.empty(), "Waiting for the Design engine…") : latest;
    }
    if (latest == null) {
      return new HarnessProgress(current.progress(), "Thinking…");
    }
    return latest.percent().isPresent() ? latest
        : new HarnessProgress(current.progress(), latest.message());
  }

  void execute(BoardBaseDbo board, Path checkout, Path logs) {
    Optional<HarnessResult> result = Optional.empty();
    Optional<String> answer = Optional.empty();
    Optional<String> error = Optional.empty();
    try {
      final HarnessRequest input = new HarnessRequest(request.choice(), saved.prompt(), checkout,
          logs.resolve(saved.id().toString()), HarnessRequest.Access.READ_ONLY,
          update -> progress = update, request.thread());
      final HarnessResult reply = invoke(board, input);
      result = Optional.of(reply);
      final Answer validated = (Answer) request.prompt().validateReply(reply.response());
      reply.threadId().ifPresent(id -> threads.remember(board.id(), saved, request.thread(), id));
      answer = Optional.of(EvidenceText.safe(validated.answer()));
    } catch (final RuntimeException failure) {
      log.warn("Advice request {} failed ({})", saved.id(), failure.getClass().getSimpleName());
      error = Optional.of(failure instanceof InvalidPromptReplyException
          ? "The AI returned an invalid reply. Send a new message to try again."
          : "Advice failed. Check the Design engine and run log before trying again.");
    }
    Thread.interrupted();
    messages.finish(saved, result, answer, error);
  }

  private HarnessResult invoke(BoardBaseDbo board, HarnessRequest input) {
    final Duration timeout = request.harness().runTimeout();
    run = runs.start(request.harness(), input, board, Optional.empty());
    try {
      return HarnessRun.await(run, timeout);
    } catch (final AgentException failure) {
      run.cancel();
      run.completion().handle((reply, cause) -> null).toCompletableFuture().join();
      throw failure;
    }
  }
}

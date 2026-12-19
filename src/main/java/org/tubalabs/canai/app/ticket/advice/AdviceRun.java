package org.tubalabs.canai.app.ticket.advice;

import java.io.IOException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.investigation.AdviceStore;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.ticket.advice.AdviceContext;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;

/** Holds admission until the worker and any interrupted harness have actually stopped. */
@RequiredArgsConstructor
@Accessors(fluent = true)
final class AdviceRun implements AutoCloseable {
  private final BoardBaseDbo board;
  private final AdviceTopic topic;
  private final AdviceStore store;
  @Getter
  private final Conversation chat;
  private final AdviceSession session;
  private final AdviceContext context;
  private final AdviceRunner runner;
  private final Permit permit;
  private final Runnable release;
  private volatile HarnessProgress progress;
  private volatile HarnessRun harness;

  HarnessProgress progress() {
    final HarnessRun current = harness;
    final HarnessProgress latest = progress;
    if (current == null) {
      return latest == null
          ? new HarnessProgress(OptionalInt.empty(), "Waiting for the advice engine…") : latest;
    }
    if (latest == null) {
      return new HarnessProgress(current.progress(), "Thinking…");
    }
    return latest.percent().isPresent() ? latest
        : new HarnessProgress(current.progress(), latest.message());
  }

  Conversation execute(Consumer<HarnessProgress> updates) throws IOException {
    final Conversation.Turn turn = chat.turns().getLast();
    try {
      runner.run(board, topic, store, turn, session, context, new AdviceRunner.Updates(report -> {
        progress = report;
        updates.accept(report);
      }, started -> harness = started));
    } catch (final IOException | RuntimeException failure) {
      fail(turn.message(), failure);
      throw failure;
    }
    return store.read().orElseThrow();
  }

  private void fail(TurnDbo turn, Exception failure) {
    final boolean interrupted = Thread.interrupted();
    try {
      final String error = failure instanceof InvalidPromptReplyException
          ? "The AI returned an invalid reply." : "Advice failed. Check engine settings and logs.";
      store.exchanges().finish(turn, interrupted ? Status.STOPPED : Status.FAILED,
          Optional.empty(), Optional.of(interrupted ? "Advice interrupted." : error));
    } catch (final IOException | RuntimeException e) {
      failure.addSuppressed(e);
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  @Override
  public void close() {
    release.run();
    permit.close();
  }
}

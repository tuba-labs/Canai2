package org.tubalabs.canai.board.ticket.subtask;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public final class SubtaskWorkflow {
  private final List<String> names;

  public enum Decision {
    RETRY, SKIP, AUTOMATIC, STOP
  }

  public SubtaskProgressDbo decide(SubtaskProgressDbo state, Decision decision, int retries) {
    if (state.failure().isEmpty() || retries < 0) {
      throw new IllegalArgumentException("Check the failed item and retry count.");
    }
    final SubtaskProgressDbo cleared = state.toBuilder().failure(Optional.empty())
        .sequence(state.sequence() + 1).build();
    return switch (decision) {
      case RETRY -> cleared;
      case SKIP -> advance(cleared, true);
      case STOP -> cleared.toBuilder().stopped(true).build();
      case AUTOMATIC -> {
        final SubtaskProgressDbo auto = cleared.toBuilder().limit(Optional.of(retries)).build();
        yield state.attempts() > retries ? advance(auto, true) : auto;
      }
    };
  }

  public SubtaskProgressDbo failed(SubtaskProgressDbo state, UUID exchange) {
    final SubtaskProgressDbo failed = state.toBuilder().attempts(state.attempts() + 1)
        .sequence(state.sequence() + 1).failure(Optional.of(exchange)).build();
    if (state.limit().isEmpty()) {
      return failed;
    }
    return decide(failed, Decision.AUTOMATIC, state.limit().get());
  }

  public SubtaskProgressDbo committed(SubtaskProgressDbo state, String commit) {
    final SubtaskProgressDbo saved = state.toBuilder().pending(Optional.empty()).checks("")
        .head(commit).sequence(state.sequence() + 1).affected(0)
        .summary(state.checks()).build();
    return state.affected() == state.item() ? advance(saved, false) : saved;
  }

  public SubtaskProgressDbo unchanged(SubtaskProgressDbo state, String head, String evidence,
      UUID exchange) {
    final SubtaskProgressDbo saved = state.toBuilder().head(head).summary(evidence)
        .lastExchange(Optional.of(exchange)).sequence(state.sequence() + 1).build();
    return advance(saved, false);
  }

  private SubtaskProgressDbo advance(SubtaskProgressDbo state, boolean skip) {
    return state.toBuilder().attempts(0)
        .completed(state.completed() + (skip ? 0 : 1)).skipped(state.skipped() + (skip ? 1 : 0))
        .current(state.item() == names.size() ? "" : names.get(state.item())).build();
  }
}

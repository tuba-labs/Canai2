package org.tubalabs.canai.board.investigation;

import java.util.UUID;
import lombok.Builder;

/** Only a human can approve the plan or authorize another run after interruption. */
@Builder(toBuilder = true)
public record CreationStateDbo(UUID attempt, UUID revision, Status status, String user,
                               int registered, int estimate, String remaining, String error,
                               UUID planRevision, boolean editWarning) {
  public enum Status {
    PLAN, RUNNING, PAUSED, STOPPED, COMPLETE, LIMIT, REJECTED, CHANGES_REQUESTED
  }

  static CreationStateDbo plan(Conversation.Turn turn) {
    final UUID attempt = turn.attempt().id();
    final UUID revision = turn.backlogPlan().map(BacklogPlan::revision).orElse(attempt);
    return new CreationStateDbo(attempt, revision, Status.PLAN, "", 0, turn.estimate(), "", "",
        revision, false);
  }

  public boolean finished() {
    return status == Status.REJECTED || status == Status.CHANGES_REQUESTED
        || status == Status.COMPLETE || status == Status.LIMIT || status == Status.STOPPED;
  }
}

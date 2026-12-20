package org.tubalabs.canai.board.ticket.evidence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo.Phase;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.integration.git.MergeRefs;

public record TicketHistory(TicketId id, TicketStatus status, Closure closure, Delivery delivery,
                            List<Transition> transitions, List<Cancellation> cancellations,
                            Optional<Checkpoint> checkpoint, List<Tested> testing,
                            List<Member> members, List<Release> releases,
                            boolean incompleteReleaseHistory, List<Refresh> refreshes,
                            List<MaintenanceEvent> maintenance) {
  public record MaintenanceEvent(UUID plan, long version, int iteration, OffsetDateTime time,
                                 Phase phase, String detail) {
  }

  public enum Delivery {
    UNKNOWN, RELEASED
  }

  public record Transition(long version, OffsetDateTime entered, TicketStatus status,
                           Optional<TicketSubState> step, Optional<TicketSubState> failedStep) {
  }

  public record Cancellation(long version, State state, Optional<TicketSubState> stoppedStep,
                             OffsetDateTime requestedAt) {
  }

  public record Checkpoint(String source, Optional<String> target, Optional<String> verified,
                           Optional<String> tag) {
    static Checkpoint from(TicketMergeDbo merge) {
      return new Checkpoint(merge.source(), merge.inputs().map(MergeRefs::target),
          merge.verified(), merge.inputs().flatMap(MergeRefs::tag).map(EvidenceText::safe));
    }
  }

  public record Tested(int iteration, Optional<Checkpoint> checkpoint) {
  }

  public record Refresh(long version, boolean automatic, String testing, String requirements,
                        OffsetDateTime started, Optional<OffsetDateTime> finished,
                        Outcome outcome) {
  }

  public record Member(TicketId ticketId, int iteration, String commit) {
  }

  public record Release(TicketId releaseId, String tag, int iteration, String commit,
                        Closure closure, boolean accepted, boolean matchesTestedCommit) {
  }
}

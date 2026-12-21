package org.tubalabs.canai.board.ticket.prompts;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.integration.git.GitRemoteProblem;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Evidence for one exchange. Recovery decisions continue to use the original failure records. */
@Builder(toBuilder = true)
public record TicketDiagnosticDbo(
    @NonNull TicketId ticketId, @NonNull UUID id, @NonNull TicketSubState stage,
    @NonNull String code, @NonNull Origin origin, @NonNull String operation,
    @NonNull String expected, @NonNull String observed, @NonNull String completed,
    @NonNull String uncertainty, Optional<String> sourceRevision, Optional<String> targetRevision,
    Optional<String> resultRevision, Optional<String> expectedRevision,
    Optional<String> observedRevision, Optional<String> contract,
    Optional<GitRemoteProblem> remoteProblem) implements TicketChild {

  public enum Origin {
    CHECKOUT, HARNESS, AGENT, VALIDATION, GIT, CLEANUP
  }

  public TicketDiagnosticDbo {
    sourceRevision = revision(sourceRevision);
    targetRevision = revision(targetRevision);
    resultRevision = revision(resultRevision);
    expectedRevision = revision(expectedRevision);
    observedRevision = revision(observedRevision);
    contract = contract == null ? Optional.empty() : contract;
    remoteProblem = remoteProblem == null ? Optional.empty() : remoteProblem;
  }

  private static Optional<String> revision(Optional<String> value) {
    return value == null ? Optional.empty() : value.filter(MergeRefs::validCommit);
  }
}

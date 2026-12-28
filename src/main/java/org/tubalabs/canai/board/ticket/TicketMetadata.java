package org.tubalabs.canai.board.ticket;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;

/**
 * The core properties available without opening the description or any child entity.
 */
@Builder(toBuilder = true)
public record TicketMetadata(
    @NonNull TicketId id,
    long version,
    @NonNull String title,
    @NonNull TicketPriority priority,
    @NonNull TicketStatus status,
    @JsonProperty("substate") @NonNull Optional<TicketSubState> ticketSubState,
    @NonNull EngineChoice suggestedDesignEngine,
    @NonNull EngineChoice suggestedImplementationEngine,
    boolean ready,
    boolean skipDesign,
    boolean aiTests,
    @NonNull OffsetDateTime created,
    @NonNull Optional<OffsetDateTime> completed,
    int responseVersion,
    String branchName,
    TicketType type,
    Optional<ReleaseCandidate> releaseCandidate,
    Optional<Maintenance> maintenance,
    Optional<CardColor> color,
    Optional<TicketSubtype> subtype,
    Optional<CodeHealthDbo> health) {

  public TicketMetadata {
    branchName = TicketBranchName.validate(id, branchName);
    type = Objects.requireNonNullElse(type, TicketType.IMPLEMENTATION);
    aiTests = type.implementation() && aiTests;
    health = Objects.requireNonNullElse(health, Optional.empty());
    TicketFields.health(type, health, ticketSubState);
    subtype = Objects.requireNonNullElse(subtype, Optional.empty());
    color = Objects.requireNonNullElse(color, Optional.empty());
    maintenance = Objects.requireNonNullElse(maintenance, Optional.empty());
    releaseCandidate = Objects.requireNonNullElse(releaseCandidate, Optional.empty());
    TicketFields.release(type, releaseCandidate, branchName);
    TicketFields.maintenance(type, maintenance, branchName, skipDesign, ticketSubState);
    TicketFields.core(title, version, responseVersion, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine);
    if ((status == TicketStatus.DONE) != completed.isPresent()
        || (status == TicketStatus.TEST && responseVersion == 0)) {
      throw new IllegalArgumentException("Inconsistent ticket lifecycle metadata.");
    }
  }

  /** The caller supplies the Needs input decision for this snapshot. */
  public boolean canMove(boolean needsInput) {
    if (type == TicketType.YOLO || type == TicketType.DREAMING
        || releaseCandidate.isPresent() || health.isPresent() || responseVersion > 0) {
      return false;
    }
    if (status == TicketStatus.TODO) {
      return !ready;
    }
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    return needsInput && status == TicketStatus.RUNNING && ticketSubState.filter(step ->
        step == steps.DESIGNING || step == steps.IMPLEMENTING || step == steps.MAINTENANCE_PLAN)
        .isPresent();
  }

  public TicketDbo withDescription(String text) {
    return new TicketDbo(id, version, title, text, priority, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine, ready, skipDesign, aiTests,
        created,
        completed, responseVersion, branchName, type, releaseCandidate, maintenance, color, subtype,
        health);
  }
}

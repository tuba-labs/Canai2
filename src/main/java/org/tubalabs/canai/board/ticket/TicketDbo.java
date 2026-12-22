package org.tubalabs.canai.board.ticket;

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

@Builder(toBuilder = true)
public record TicketDbo(
    @NonNull TicketId id,
    long version,
    @NonNull String title,
    @NonNull String text,
    @NonNull TicketPriority priority,
    @NonNull TicketStatus status,
    @NonNull Optional<TicketSubState> ticketSubState,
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

  public TicketDbo {
    branchName = TicketBranchName.validate(id, branchName);
    type = Objects.requireNonNullElse(type, TicketType.IMPLEMENTATION);
    aiTests = type.standardImplementation() && aiTests;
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
  }

  public TicketDbo(TicketId id, long version, String title, String text, TicketPriority priority,
      TicketStatus status, Optional<TicketSubState> ticketSubState,
      EngineChoice suggestedDesignEngine, EngineChoice suggestedImplementationEngine,
      boolean ready, OffsetDateTime created, Optional<OffsetDateTime> completed,
      int responseVersion, String branchName) {
    this(id, version, title, text, priority, status, ticketSubState, suggestedDesignEngine,
        suggestedImplementationEngine, ready, false, false, created, completed, responseVersion,
        branchName, TicketType.IMPLEMENTATION, Optional.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty());
  }

  public TicketMetadata metadata() {
    return new TicketMetadata(id, version, title, priority, status, ticketSubState,
        suggestedDesignEngine, suggestedImplementationEngine, ready, skipDesign, aiTests,
        created,
        completed, responseVersion, branchName, type, releaseCandidate, maintenance, color, subtype,
        health);
  }
}

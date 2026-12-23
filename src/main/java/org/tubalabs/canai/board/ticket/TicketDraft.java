package org.tubalabs.canai.board.ticket;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Core properties for the initial version of a ticket. */
@Builder(toBuilder = true)
public record TicketDraft(
    @NonNull String title,
    @NonNull String text,
    @NonNull TicketPriority priority,
    boolean ready,
    boolean skipDesign,
    boolean aiTests,
    @NonNull EngineChoice designEngine,
    @NonNull EngineChoice implementationEngine,
    @NonNull String branchSuffix,
    Optional<TicketId> candidateId,
    Optional<ReleaseCandidate> releaseCandidate,
    Optional<Instant> releaseTagSuggestedAt,
    Optional<Maintenance> maintenance,
    TicketType type,
    Optional<CardColor> color,
    Optional<TicketSubtype> subtype,
    Optional<CodeHealthDbo> health) {

  public TicketDraft {
    if (type == TicketType.YOLO) {
      ready = false;
      skipDesign = false;
      branchSuffix = "";
      if (!"codex".equals(implementationEngine.harness())) {
        throw new IllegalArgumentException("Choose Codex for YOLO execution.");
      }
    }
    candidateId = Objects.requireNonNullElse(candidateId, Optional.empty());
    health = Objects.requireNonNullElse(health, Optional.empty());
    subtype = Objects.requireNonNullElse(subtype, Optional.empty());
    color = Objects.requireNonNullElse(color, Optional.empty());
    maintenance = Objects.requireNonNullElse(maintenance, Optional.empty());
    releaseCandidate = Objects.requireNonNullElse(releaseCandidate, Optional.empty());
    if (maintenance.isPresent()) {
      type = TicketType.MAINTENANCE;
    } else if (releaseCandidate.isPresent()) {
      type = TicketType.RELEASE_CANDIDATE;
    } else {
      type = Objects.requireNonNullElse(type, TicketType.IMPLEMENTATION);
    }
    if ((type == TicketType.CODE_HEALTH) != health.isPresent()) {
      throw new IllegalArgumentException("Code health requires a pinned review.");
    }
    if (type == TicketType.TEST_FEATURE) {
      branchSuffix = "";
    }
    if (type == TicketType.MICRO_IMPLEMENTATION) {
      skipDesign = true;
    }
    aiTests = aiTests && type.standardImplementation();
    releaseTagSuggestedAt = Objects.requireNonNullElse(releaseTagSuggestedAt, Optional.empty());
  }

  public TicketDraft(String title, String text, TicketPriority priority, boolean ready,
      EngineChoice designEngine, EngineChoice implementationEngine, String branchSuffix,
      Optional<TicketId> candidateId) {
    this(title, text, priority, ready, false, false, designEngine, implementationEngine, branchSuffix,
        candidateId, Optional.empty(), Optional.empty(), Optional.empty(),
        TicketType.IMPLEMENTATION, Optional.empty(), Optional.empty(), Optional.empty());
  }

  public TicketDraft(String title, String text, TicketPriority priority, boolean ready,
      EngineChoice designEngine, EngineChoice implementationEngine, String branchSuffix) {
    this(title, text, priority, ready, designEngine, implementationEngine, branchSuffix,
        Optional.empty());
  }

  public TicketDraft(String title, String text, TicketPriority priority, boolean ready,
      EngineChoice designEngine, EngineChoice implementationEngine) {
    this(title, text, priority, ready, designEngine, implementationEngine, "");
  }

  public static TicketDraft release(ReleaseCandidate release, TicketId candidateId,
      Instant openedAt, EngineChoice design, EngineChoice implementation) {
    final Optional<Instant> suggestedAt = release.tagName()
        .equals(ReleaseCandidate.suggestTag(openedAt, candidateId))
        ? Optional.of(openedAt) : Optional.empty();
    return new TicketDraft(release.title(), "", TicketPriority.MEDIUM, false, false, false, design,
        implementation, "", Optional.of(candidateId), Optional.of(release), suggestedAt,
        Optional.empty(), TicketType.RELEASE_CANDIDATE, Optional.empty(), Optional.empty(),
        Optional.empty());
  }

  public TicketDbo allocate(TicketId id, OffsetDateTime created) {
    final Optional<ReleaseCandidate> release = releaseTagSuggestedAt.isEmpty() ? releaseCandidate
        : releaseCandidate.map(fields -> fields.toBuilder().tagName(
            ReleaseCandidate.suggestTag(releaseTagSuggestedAt.orElseThrow(), id)).build());
    final boolean dream = type == TicketType.DREAMING || type == TicketType.CODE_HEALTH;
    return new TicketDbo(id, 1, release.map(ReleaseCandidate::title).orElse(title), text, priority,
        dream ? TicketStatus.RUNNING : TicketStatus.TODO,
        type == TicketType.CODE_HEALTH ? Optional.of(TicketStatus.RUNNING.substate().CODE_HEALTH)
            : dream ? Optional.of(TicketStatus.RUNNING.substate().DREAMING) : Optional.empty(),
        designEngine, implementationEngine, ready, skipDesign,
        aiTests, created, Optional.empty(), 0, TicketBranchName.fromSuffix(id, branchSuffix),
        type(), release, maintenance, color, subtype,
        health);
  }
}

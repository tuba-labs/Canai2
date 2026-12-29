package org.tubalabs.canai.board.ticket;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.tools.MetadataText;

public final class TicketFields {
  public static final int TITLE_MAX_LENGTH = 512;
  public static final int QUICK_TITLE_LENGTH = 80;

  private TicketFields() {
  }

  public static void title(String value) {
    line(value, "title", TITLE_MAX_LENGTH);
  }

  public static String line(String value, String field, int limit) {
    Objects.requireNonNull(value, field);
    if (value.isBlank() || value.length() > limit || !MetadataText.singleLine(value)) {
      throw new IllegalArgumentException("Invalid " + field + ".");
    }
    return value;
  }

  public static void user(String userId) {
    line(userId, "user ID", 256);
  }

  public static void state(TicketStatus status, Optional<TicketSubState> substate) {
    if (substate.isPresent() && substate.orElseThrow().status() != status) {
      throw new IllegalArgumentException("Substate " + substate.get() + " does not belong to "
          + status + ".");
    }
  }

  public static void engine(EngineChoice choice) {
    if (choice.harness() != null) {
      line(choice.harness(), "harness", 128);
    }
    if (choice.mode() != null) {
      line(choice.mode().modelName(), "model", 256);
    }
    if (choice.harness() == null && choice.mode() == null && choice.effort() == null) {
      throw new IllegalArgumentException("Empty engine choice.");
    }
  }

  static void core(String title, long version, int responseVersion, TicketStatus status,
      Optional<TicketSubState> substate, EngineChoice design, EngineChoice implementation) {
    title(title);
    if (version < 1 || responseVersion < 0) {
      throw new IllegalArgumentException("Invalid ticket version or testing iteration.");
    }
    state(status, substate);
    ticketEngine(design);
    ticketEngine(implementation);
  }

  static void health(TicketType type, Optional<CodeHealthDbo> health,
      Optional<TicketSubState> step) {
    if ((type == TicketType.CODE_HEALTH) != health.isPresent()
        || step.filter(value -> (value == TicketStatus.RUNNING.substate().CODE_HEALTH)
            != health.filter(CodeHealthDbo::investigating).isPresent()).isPresent()) {
      throw new IllegalArgumentException("Code health requires a pinned review.");
    }
  }

  static void maintenance(TicketType type, Optional<Maintenance> maintenance, String branch,
      boolean skipDesign, Optional<TicketSubState> step) {
    if (type == TicketType.DREAMING && (!branch.isEmpty() || skipDesign)
        || step.filter(value -> (value == TicketStatus.RUNNING.substate().DREAMING)
            != (type == TicketType.DREAMING)).isPresent()) {
      throw new IllegalArgumentException("Inconsistent Dreaming ticket settings.");
    }
    if (type == TicketType.YOLO && (!branch.isEmpty() || skipDesign)
        || step.filter(value -> value.name().startsWith("YOLO_") != (type == TicketType.YOLO))
            .isPresent()) {
      throw new IllegalArgumentException("Inconsistent YOLO ticket settings.");
    }
    if ((type == TicketType.MAINTENANCE) != maintenance.isPresent()
        || maintenance.isPresent() && (!branch.isEmpty() || skipDesign)
        || step.filter(value -> value.name().startsWith("MAINTENANCE_")
            != maintenance.isPresent()).isPresent()) {
      throw new IllegalArgumentException("Inconsistent maintenance ticket settings.");
    }
  }

  static void release(TicketType type, Optional<ReleaseCandidate> release, String branchName) {
    if ((type == TicketType.RELEASE_CANDIDATE) != release.isPresent()
        || (release.isPresent() && !branchName.isEmpty())) {
      throw new IllegalArgumentException("Inconsistent release candidate metadata.");
    }
  }

  public static void ticketEngine(EngineChoice choice) {
    if (choice.harness() == null) {
      throw new IllegalArgumentException("Choose a harness for the ticket engine.");
    }
    engine(choice);
  }

  public static UUID uuid(String text) {
    final UUID id = UUID.fromString(text);
    if (!id.toString().equals(text)) {
      throw new IllegalArgumentException("Expected a canonical UUID.");
    }
    return id;
  }
}

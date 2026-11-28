package org.tubalabs.canai.board.ticket;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.tools.MetadataText;

public final class TicketFields {
  private TicketFields() {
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
      Optional<TicketSubState> substate, Optional<EngineChoice> design,
      Optional<EngineChoice> implementation) {
    line(title, "title", 512);
    if (version < 1 || responseVersion < 0) {
      throw new IllegalArgumentException("Invalid ticket version or testing iteration.");
    }
    state(status, substate);
    design.ifPresent(TicketFields::engine);
    implementation.ifPresent(TicketFields::engine);
  }

  public static UUID uuid(String text) {
    final UUID id = UUID.fromString(text);
    if (!id.toString().equals(text)) {
      throw new IllegalArgumentException("Expected a canonical UUID.");
    }
    return id;
  }
}

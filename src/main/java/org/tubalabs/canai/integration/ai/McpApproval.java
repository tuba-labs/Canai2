package org.tubalabs.canai.integration.ai;

import java.util.UUID;

/** Public display fields only. The provider request ID stays with its own running turn. */
public record McpApproval(UUID id, String tool, String action, String cost) {
  @FunctionalInterface
  public interface Decision {
    boolean respond(UUID id, boolean allow);
  }
}

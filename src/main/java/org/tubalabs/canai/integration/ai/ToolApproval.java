package org.tubalabs.canai.integration.ai;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/** Public display fields only. The provider request ID stays with its own running turn. */
public record ToolApproval(UUID id, String tool, String action, String cost,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Command command) {
  public ToolApproval(UUID id, String tool, String action, String cost) {
    this(id, tool, action, cost, null);
  }

  /** The provider supplies a single shell line including all quoting and arguments. */
  public record Command(String line, String directory) {
  }

  @FunctionalInterface
  public interface Decision {
    boolean respond(UUID id, boolean allow);
  }
}

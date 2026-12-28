package org.tubalabs.canai.board.ticket;

import java.util.Objects;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;

/** The user selects the capability and resource. Agents cannot supply executable arguments. */
public record Maintenance(@NonNull Scope scope, String resource) {
  public Maintenance {
    resource = Objects.toString(resource, "").strip();
    if (scope == Scope.LOCAL_FILESYSTEM || scope == Scope.REPOSITORY) {
      TicketFields.line(resource, "maintenance file", 1024);
      if (!EvidenceText.safe(resource).equals(resource) || resource.contains("://")
          || resource.codePoints().anyMatch(value -> Character.getType(value) == Character.FORMAT
              || Character.isISOControl(value))) {
        throw new IllegalArgumentException("Use a plain file path without credentials.");
      }
    } else if (!resource.isEmpty()) {
      throw new IllegalArgumentException("Unexpected maintenance file.");
    }
  }

  public enum Scope {
    READ_ONLY, REPOSITORY, LOCAL_FILESYSTEM, HOST, ADMINISTRATOR, CODEBASE_MEMORY, BLENDER
  }
}

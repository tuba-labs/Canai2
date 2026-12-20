package org.tubalabs.canai.app.notification.problems;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;

@Builder(toBuilder = true)
record ProblemWatchDbo(UUID id, String board, UUID destination, UUID subscription,
                       boolean ticketsChecked, boolean linksChecked) {
  static UUID key(String board, UUID destination) {
    return UUID.nameUUIDFromBytes((board + "/" + destination).getBytes(StandardCharsets.UTF_8));
  }

  boolean observed(Area area) {
    return switch (area) {
      case TICKETS -> ticketsChecked;
      case KNOWLEDGE_LINKS -> linksChecked;
      default -> true;
    };
  }

  ProblemWatchDbo afterScan(Set<Area> unknown) {
    return toBuilder().ticketsChecked(ticketsChecked || !unknown.contains(Area.TICKETS))
        .linksChecked(linksChecked || !unknown.contains(Area.KNOWLEDGE_LINKS)).build();
  }
}

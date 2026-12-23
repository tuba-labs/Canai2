package org.tubalabs.canai.board.ticket;

import java.util.Optional;
import lombok.NonNull;

/** The ticket types an investigation can propose. No authorization travels with a draft. */
public record TicketWork(@NonNull TicketType type, @NonNull String scope, @NonNull String resource) {
  public static final TicketWork IMPLEMENTATION = new TicketWork(TicketType.IMPLEMENTATION, "", "");

  public TicketWork {
    if (type == TicketType.MAINTENANCE) {
      new Maintenance(Maintenance.Scope.valueOf(scope), resource);
    } else if (!scope.isEmpty() || !resource.isEmpty() || !supported(type)) {
      throw new IllegalArgumentException("Check the proposed ticket type and maintenance access.");
    }
  }

  public static boolean supported(TicketType type) {
    return type == TicketType.IMPLEMENTATION || type == TicketType.MICRO_IMPLEMENTATION
        || type == TicketType.SEQUENTIAL || type == TicketType.TEST_FEATURE
        || type == TicketType.MAINTENANCE
        || type == TicketType.YOLO;
  }

  public Optional<Maintenance> maintenance() {
    return type == TicketType.MAINTENANCE
        ? Optional.of(new Maintenance(Maintenance.Scope.valueOf(scope), resource))
        : Optional.empty();
  }
}

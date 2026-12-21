package org.tubalabs.canai.app.usage;

import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.usage.UsageDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

@Component
@RequiredArgsConstructor
final class QueueObserver {
  private final UsageHistory history;

  @EventListener
  void changed(QueueChange change) {
    final TicketTimeDbo event = change.event();
    final TicketId id = event.ticketId();
    try {
      final Kind queue = switch (event.phase()) {
        case READY, QUEUED -> Kind.WORKER;
        case MERGE_QUEUE -> Kind.MERGE;
        default -> null;
      };
      final long at = event.at().toInstant().toEpochMilli();
      if (queue != null && change.store().isYolo(id)) {
        return;
      }
      history.board(change.board()).transition(UsageDbo.builder().id(event.id())
          .ticket(id.value()).start(at).end(at).kind(queue)
          .dimensions(queue == null ? null : selection(change.store(), id)).build());
    } catch (final IOException | RuntimeException unavailable) {
      history.missed(change.board());
    }
  }

  private static Dimensions selection(TicketGitRepoStorage store, TicketId id) {
    final TicketMetadata ticket = store.metadata(id);
    final List<String> categories = store.categories().list(id).stream()
        .map(link -> link.categoryId()).toList();
    final String step = ticket.ticketSubState().map(state -> state.name())
        .orElseGet(() -> switch (ticket.type()) {
          case MAINTENANCE -> "MAINTENANCE_PLAN";
          case MICRO_IMPLEMENTATION -> "MICRO_IMPLEMENTATION";
          default -> ticket.skipDesign() ? "IMPLEMENTING" : "DESIGNING";
        });
    final boolean design = step.equals("DESIGNING") || step.equals("MAINTENANCE_PLAN");
    final String work = switch (step) {
      case "IMPLEMENTING" -> "IMPLEMENTATION";
      case "DESIGNING" -> "DESIGN";
      case "MERGING" -> "MERGE";
      case "REVERTING" -> "REVERT";
      default -> step;
    };
    return Dimensions.of(categories, design ? ticket.suggestedDesignEngine()
        : ticket.suggestedImplementationEngine(), work);
  }
}

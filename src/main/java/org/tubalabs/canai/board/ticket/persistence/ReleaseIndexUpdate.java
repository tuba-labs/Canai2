package org.tubalabs.canai.board.ticket.persistence;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kotlinx.collections.immutable.PersistentMap;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;

/** Copy only the membership lists touched by a publication. */
@RequiredArgsConstructor
final class ReleaseIndexUpdate {
  private final PersistentMap<TicketId, List<ReleaseMemberDbo>> current;
  private final Map<TicketId, List<ReleaseMemberDbo>> changes = new HashMap<>();

  void replace(CachedTicket previous, CachedTicket next) {
    final List<ReleaseMemberDbo> before = previous == null ? List.of() : previous.members();
    final List<ReleaseMemberDbo> after = next == null ? List.of() : next.members();
    if (!before.equals(after)) {
      before.forEach(member -> edit(member.included()).remove(member));
      after.forEach(member -> edit(member.included()).add(member));
    }
  }

  private List<ReleaseMemberDbo> edit(TicketId id) {
    return changes.computeIfAbsent(id,
        key -> new ArrayList<>(current.getOrDefault(key, List.of())));
  }

  PersistentMap<TicketId, List<ReleaseMemberDbo>> finish() {
    if (changes.isEmpty()) {
      return current;
    }
    final PersistentMap.Builder<TicketId, List<ReleaseMemberDbo>> result = current.builder();
    changes.forEach((id, memberships) -> {
      if (memberships.isEmpty()) {
        result.remove(id);
      } else {
        memberships.sort(Comparator.comparing(member -> member.ticketId().value()));
        result.put(id, List.copyOf(memberships));
      }
    });
    return result.build();
  }
}

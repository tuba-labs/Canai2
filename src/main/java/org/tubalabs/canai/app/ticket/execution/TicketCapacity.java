package org.tubalabs.canai.app.ticket.execution;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.BoardSettingsDbo;

/** Reassign live work to its board's reservations first on every scheduling pass. */
final class TicketCapacity {
  private final Map<BoardBaseDbo, BoardSettingsDbo> settings;
  private final Map<String, Integer> reserved = new HashMap<>();
  private int shared;

  TicketCapacity(int shared, Map<BoardBaseDbo, BoardSettingsDbo> settings) {
    this.shared = shared;
    this.settings = settings;
    settings.forEach((board, values) -> {
      if (values.reservedWorkers() > 0) {
        reserved.put(board.id(), values.reservedWorkers());
      }
    });
  }

  Set<BoardBaseDbo> boards() {
    return settings.keySet();
  }

  boolean singleImplementation(BoardBaseDbo board) {
    return settings.get(board).singleImplementation();
  }

  boolean available() {
    return shared > 0 || !reserved.isEmpty();
  }

  boolean available(String board) {
    return shared > 0 || reserved.containsKey(board);
  }

  /** Only shared starts take a turn in the rotation across boards. */
  boolean occupy(String board) {
    final Integer remaining = reserved.get(board);
    if (remaining == null) {
      shared--;
      return true;
    }
    if (remaining == 1) {
      reserved.remove(board);
    } else {
      reserved.put(board, remaining - 1);
    }
    return false;
  }
}

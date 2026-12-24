package org.tubalabs.canai.integration.notification.matrix.session;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

/** The address is the immutable conversation identity. Never include mutable credentials. */
public record MatrixRoute(String board, UUID session, String room) {
  private static final String PREFIX = "managed ";

  public MatrixRoute {
    requireBoard(board);
    MatrixAddress.requireRoom(room);
  }

  static void requireBoard(String board) {
    if (!board.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
      throw new IllegalArgumentException("Choose a Matrix session on this board.");
    }
  }

  public Access access() {
    return new Access(PREFIX + board + " " + session + " " + room, "");
  }

  public static Optional<MatrixRoute> parse(Access access) {
    if (!access.address().startsWith(PREFIX)) {
      return Optional.empty();
    }
    final String[] parts = access.address().split(" ", -1);
    if (parts.length == 4) {
      return Optional.of(new MatrixRoute(parts[1], identifier(parts[2]), parts[3]));
    }
    throw new IllegalArgumentException("Choose a Matrix session and enter a room ID.");
  }

  public static UUID identifier(String value) {
    try {
      final UUID id = UUID.fromString(value);
      if (id.toString().equals(value)) {
        return id;
      }
    } catch (final IllegalArgumentException invalid) {
      // Never echo submitted access fields.
    }
    throw new InvalidSetting("matrixSession", "Choose a saved Matrix session.");
  }

  @Override
  public String toString() {
    return "[private Matrix route]";
  }
}

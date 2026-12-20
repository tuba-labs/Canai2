package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;

/** A checked snapshot. The device and destination revisions are checked again during save. */
public record MatrixConnection(MatrixSessionDbo profile, String room, boolean encrypted,
                               boolean fresh) {
  MatrixSessionDbo permitted() {
    if (encrypted || profile.plainRooms().contains(room)) {
      return profile;
    }
    final Set<String> rooms = new LinkedHashSet<>(profile.plainRooms());
    rooms.add(room);
    return profile.toBuilder().plainRooms(rooms).revision(UUID.randomUUID()).build();
  }

  public String notice() {
    return "Connected. Sender joined and can post. " + (encrypted
        ? "Encrypted room. Verify recipient fingerprints in Manage Matrix sessions before testing."
        : "Unencrypted room. Delivery allowed for this room.") + " Destination saved.";
  }

  @Override
  public String toString() {
    return "[private Matrix connection]";
  }

  @FunctionalInterface
  public interface Save {
    boolean destination(Access access) throws IOException;
  }
}

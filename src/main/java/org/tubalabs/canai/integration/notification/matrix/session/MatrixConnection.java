package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;

/** Owns a newly issued password session until the destination and device are both saved. */
@AllArgsConstructor(access = AccessLevel.PACKAGE)
@Accessors(fluent = true)
@Getter
public final class MatrixConnection implements AutoCloseable {
  private final MatrixSessionDbo profile;
  private final String room;
  private final boolean encrypted;
  private final boolean fresh;
  @Getter(AccessLevel.NONE)
  private Optional<Runnable> retire;

  void installed() {
    retire = Optional.empty();
  }

  @Override
  public void close() {
    final Optional<Runnable> cleanup = retire;
    retire = Optional.empty();
    cleanup.ifPresent(Runnable::run);
  }

  MatrixSessionDbo permitted() {
    if (encrypted || profile.plainRooms().contains(room)) {
      return profile;
    }
    final Set<String> rooms = new LinkedHashSet<>(profile.plainRooms());
    rooms.add(room);
    return profile.toBuilder().plainRooms(rooms).revision(UUID.randomUUID()).build();
  }

  public String notice(boolean trustAllDevices) {
    final String guidance;
    if (!encrypted) {
      guidance = "Unencrypted room. Delivery allowed for this room.";
    } else if (trustAllDevices) {
      guidance = "Encrypted room. This destination accepts valid devices automatically. "
          + "Use Send test to check delivery.";
    } else {
      guidance = "Encrypted room. Open Review devices to compare fingerprints before testing.";
    }
    return "Connected. Sender joined and can post. " + guidance + " Destination saved.";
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

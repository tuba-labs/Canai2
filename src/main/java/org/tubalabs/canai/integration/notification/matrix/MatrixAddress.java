package org.tubalabs.canai.integration.notification.matrix;

import java.net.URI;
import java.util.stream.Stream;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;

/** The full route binds queued work and transaction IDs to one homeserver, device and room. */
public record MatrixAddress(String homeserver, String sender, String device, String room) {
  public static final String PROVIDER = "Matrix";

  public MatrixAddress {
    requireDevice(homeserver, sender, device);
    requireRoom(room);
  }

  public static void requireDevice(String homeserver, String sender, String device) {
    requireHomeserver(homeserver);
    if (!sender.matches("@[^:\\s]+:\\S+")) {
      throw new InvalidSetting("sender", "Enter the full Matrix sender ID, including its server.");
    }
    if (!device.matches("[A-Za-z0-9_-]{1,128}")) {
      throw new InvalidSetting("device", "Use letters, digits, underscores or hyphens "
          + "for the Matrix device ID.");
    }
  }

  public static void requireHomeserver(String homeserver) {
    final URI base = server(homeserver);
    if (!"https".equals(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null
        || base.getQuery() != null || base.getFragment() != null || base.getPort() == 0
        || base.getPort() > 65535 || !base.getRawPath().matches("(/[a-zA-Z0-9_-]+)*")) {
      throw invalidServer();
    }
  }

  public static void requireRoom(String room) {
    if (!room.matches("!\\S+")) {
      throw new InvalidSetting("room", "Enter the internal Matrix room ID starting with !.");
    }
  }

  private static URI server(String value) {
    try {
      return URI.create(value);
    } catch (final IllegalArgumentException malformed) {
      throw invalidServer();
    }
  }

  private static IllegalArgumentException invalidServer() {
    return new InvalidSetting("homeserver",
        "Use an HTTPS homeserver URL without credentials or query.");
  }

  public static Access input(String homeserver, String sender, String device, String room) {
    if (Stream.of(homeserver, sender, device, room).allMatch(String::isBlank)) {
      return new Access("", "");
    }
    final MatrixAddress address = new MatrixAddress(homeserver.strip().replaceFirst("/$", ""),
        sender.strip(), device.strip(), room.strip());
    return new Access(String.join(" ", address.homeserver, address.sender, address.device,
        address.room), "");
  }

  public static MatrixAddress parse(Access access) {
    final String[] parts = access.address().split(" ", -1);
    if (parts.length != 4) {
      throw new InvalidSetting("homeserver", "Set the Matrix homeserver, sender, device and room.");
    }
    return new MatrixAddress(parts[0], parts[1], parts[2], parts[3]);
  }

  @Override
  public String toString() {
    return "[private Matrix destination]";
  }
}

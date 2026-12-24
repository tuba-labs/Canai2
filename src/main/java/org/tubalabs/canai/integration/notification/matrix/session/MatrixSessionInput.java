package org.tubalabs.canai.integration.notification.matrix.session;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

public record MatrixSessionInput(String name, String homeserver, String sender, String device,
                                 String token, String fingerprints, boolean clearTrust,
                                 String rooms, boolean clearRooms) {
  private static final SecureRandom RANDOM = new SecureRandom();

  public MatrixSessionInput {
    name = name.strip();
    homeserver = homeserver.strip().replaceFirst("/$", "");
    sender = sender.strip();
    device = device.strip();
    token = token.strip();
    if (name.isEmpty() || name.length() > 80 || !token.isEmpty() && name.contains(token)) {
      throw new InvalidSetting("name", "Enter a public session name of 1 to 80 characters.");
    }
    if (!token.isEmpty() && !token.matches("[!-~]+")) {
      throw new InvalidSetting("accessToken",
          "Enter the access token without spaces or line breaks.");
    }
    if (clearTrust && !fingerprints.isBlank() || clearRooms && !rooms.isBlank()) {
      final String field = clearTrust && !fingerprints.isBlank() ? "fingerprints" : "plainRooms";
      throw new InvalidSetting(field, "Either replace a list or clear it.");
    }
  }

  MatrixSessionDbo create(String board) {
    MatrixAddress.requireDevice(homeserver, sender, device);
    if (token.isEmpty()) {
      throw new InvalidSetting("accessToken", "Enter the Matrix access token for this device.");
    }
    final byte[] secret = new byte[32];
    RANDOM.nextBytes(secret);
    return new MatrixSessionDbo(board, UUID.randomUUID(), UUID.randomUUID(), name, homeserver,
        sender, device, token, Base64.getEncoder().encodeToString(secret), trusted(), plainRooms());
  }

  MatrixSessionDbo update(MatrixSessionDbo saved) {
    if (!homeserver.isEmpty() || !sender.isEmpty() || !device.isEmpty()) {
      throw new IllegalArgumentException("Add a new session to change the Matrix device.");
    }
    if (name.contains(saved.accessToken()) || name.contains(saved.passphrase())) {
      throw new InvalidSetting("name", "Use a public name without credentials.");
    }
    return saved.toBuilder().revision(UUID.randomUUID()).name(name)
        .accessToken(token.isEmpty() ? saved.accessToken() : token)
        .trusted(fingerprints.isBlank() && !clearTrust ? saved.trusted() : trusted())
        .plainRooms(rooms.isBlank() && !clearRooms ? saved.plainRooms() : plainRooms()).build();
  }

  static void checkUnique(MatrixSessionDbo row, List<MatrixSessionDbo> sessions) {
    for (final MatrixSessionDbo other : sessions) {
      if (other.id().equals(row.id())) {
        continue;
      }
      if (other.name().equalsIgnoreCase(row.name())) {
        throw new InvalidSetting("name", "Use a unique session name on this board.");
      }
      if (other.device().equals(row.device()) && other.sender().equals(row.sender())
          && sameServer(other, row)) {
        throw new InvalidSetting("device", "Reuse the saved session for this Matrix device.");
      }
    }
  }

  static boolean sameServer(MatrixSessionDbo first, MatrixSessionDbo second) {
    final URI left = URI.create(first.homeserver());
    final URI right = URI.create(second.homeserver());
    return left.getHost().equalsIgnoreCase(right.getHost())
        && (left.getPort() == -1 ? 443 : left.getPort())
            == (right.getPort() == -1 ? 443 : right.getPort())
        && left.getPath().equals(right.getPath());
  }

  private Map<String, Map<String, String>> trusted() {
    final Map<String, Map<String, String>> result = new LinkedHashMap<>();
    for (final String line : lines(fingerprints)) {
      final String[] parts = line.split("\\s+");
      if (parts.length != 3 || !parts[0].matches("@[^:\\s]+:\\S+")
          || !parts[2].matches("[A-Za-z0-9+/]{43}")
          || result.computeIfAbsent(parts[0], key -> new LinkedHashMap<>())
              .putIfAbsent(parts[1], parts[2]) != null) {
        throw new InvalidSetting("fingerprints",
            "Enter each trusted device once with its full user ID, "
            + "device ID and 43-character Ed25519 fingerprint.");
      }
    }
    return result;
  }

  private Set<String> plainRooms() {
    final Set<String> result = new LinkedHashSet<>(lines(rooms));
    try {
      result.forEach(MatrixAddress::requireRoom);
    } catch (final InvalidSetting invalid) {
      throw new InvalidSetting("plainRooms", invalid.getMessage(), invalid);
    }
    return result;
  }

  private static List<String> lines(String text) {
    return text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
  }

  @Override
  public String toString() {
    return "[private Matrix input]";
  }
}

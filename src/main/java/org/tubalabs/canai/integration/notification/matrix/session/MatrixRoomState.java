package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import lombok.RequiredArgsConstructor;

/** Retain encryption observations independently of the device store and current sender. */
@RequiredArgsConstructor
final class MatrixRoomState {
  private final MatrixStorage storage;
  private final Path root;
  private final String device;
  private final String homeserver;

  private Path state(boolean create) throws IOException {
    return storage.child(root.resolve("state-" + device), create);
  }

  private String receipt(String room) {
    return "encrypted-" + (root.equals(storage.root()) ? device + "-" : "") + key(room);
  }

  // A second sender may already have plaintext permission for this same room.
  private String serverReceipt(String room) {
    final URI uri = URI.create(homeserver);
    final String server = uri.getHost().toLowerCase(Locale.ROOT) + ":"
        + (uri.getPort() == -1 ? 443 : uri.getPort()) + uri.getPath();
    return "room-encrypted-" + key(server + "\n" + room);
  }

  boolean encrypted(String room) throws IOException {
    final String marker = "encrypted-" + key(room);
    return exists(storage.root().resolve(serverReceipt(room)))
        || exists(root.resolve(receipt(room)))
        || exists(state(false).resolve(marker))
        || exists(inventory(room));
  }

  private boolean exists(Path path) throws IOException {
    if (Files.notExists(path, NOFOLLOW_LINKS)) {
      return false;
    }
    storage.checkFile(path);
    return true;
  }

  // A device that cannot be reopened may hold the only evidence for another sender.
  void preserveProtection(String room) throws IOException {
    if (encrypted(room)) {
      remember(storage.root(), serverReceipt(room));
    }
  }

  void remember(String room) throws IOException {
    remember(storage.root(), serverReceipt(room));
    remember(root, receipt(room));
    remember(state(true), "encrypted-" + key(room));
  }

  private void remember(Path root, String marker) throws IOException {
    if (!exists(root.resolve(marker))) {
      final Path temp = Files.createTempFile(root, ".encrypted-", ".tmp");
      try {
        storage.checkFile(temp);
        Files.writeString(temp, "true", NOFOLLOW_LINKS);
        Files.move(temp, root.resolve(marker), ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(temp);
      }
    }
  }

  Path inventory(String room) throws IOException {
    final Path file = state(false).resolve("devices-" + key(room));
    if (!Files.notExists(file, NOFOLLOW_LINKS)) {
      storage.checkFile(file);
    }
    return file;
  }

  private static String key(String room) {
    return MatrixStoreCipher.digest(room.getBytes(UTF_8));
  }
}

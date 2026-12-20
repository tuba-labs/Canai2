package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;

/** Share state.cjs's permanent encryption marker, including before the first delivery. */
@RequiredArgsConstructor
final class MatrixRoomState {
  private final MatrixDirectory directory;
  private final MatrixSessionDbo row;

  boolean encrypted(String room) throws IOException {
    final String marker = "encrypted-" + key(room);
    return exists(directory.session(row.id(), false).resolve(marker))
        || exists(directory.deviceState(row, false).resolve(marker))
        || exists(inventory(room));
  }

  private boolean exists(Path path) throws IOException {
    if (Files.notExists(path, NOFOLLOW_LINKS)) {
      return false;
    }
    directory.checkFile(path);
    return true;
  }

  void remember(String room) throws IOException {
    final String marker = "encrypted-" + key(room);
    remember(directory.session(row.id(), false), marker);
    remember(directory.deviceState(row, true), marker);
  }

  private void remember(Path root, String marker) throws IOException {
    if (!exists(root.resolve(marker))) {
      final Path temp = Files.createTempFile(root, ".encrypted-", ".tmp");
      try {
        directory.checkFile(temp);
        Files.writeString(temp, "true", NOFOLLOW_LINKS);
        Files.move(temp, root.resolve(marker), ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(temp);
      }
    }
  }

  Path inventory(String room) throws IOException {
    final Path file = directory.deviceState(row, false).resolve("devices-" + key(room));
    if (!Files.notExists(file, NOFOLLOW_LINKS)) {
      directory.checkFile(file);
    }
    return file;
  }

  private static String key(String room) {
    try {
      final byte[] digest = MessageDigest.getInstance("SHA-256").digest(room.getBytes(UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (final NoSuchAlgorithmException failure) {
      throw new IllegalStateException(failure);
    }
  }
}

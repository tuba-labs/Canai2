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
    final Path path = directory.deviceState(row, false).resolve(marker(room));
    if (Files.notExists(path, NOFOLLOW_LINKS)) {
      return false;
    }
    directory.checkFile(path);
    return true;
  }

  void remember(String room) throws IOException {
    if (!encrypted(room)) {
      final Path root = directory.deviceState(row, true);
      final Path temp = Files.createTempFile(root, ".encrypted-", ".tmp");
      try {
        directory.checkFile(temp);
        Files.writeString(temp, "true", NOFOLLOW_LINKS);
        Files.move(temp, root.resolve(marker(room)), ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(temp);
      }
    }
  }

  private static String marker(String room) {
    try {
      final byte[] digest = MessageDigest.getInstance("SHA-256").digest(room.getBytes(UTF_8));
      return "encrypted-" + HexFormat.of().formatHex(digest);
    } catch (final NoSuchAlgorithmException failure) {
      throw new IllegalStateException(failure);
    }
  }
}

package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Bind approval to a regular file's identity and bytes without saving any file contents. */
public final class MaintenanceTarget {
  private MaintenanceTarget() {
  }

  static void requireLocal(Path path) throws IOException {
    if (!path.isAbsolute() || !path.equals(path.normalize()) || path.toString().startsWith("\\\\")
        || !path.toRealPath().equals(path)) {
      throw new IOException("Expected a canonical local path.");
    }
    for (Path part = path; part != null; part = part.getParent()) {
      final BasicFileAttributes attributes =
          Files.readAttributes(part, BasicFileAttributes.class, NOFOLLOW_LINKS);
      if (attributes.isSymbolicLink() || attributes.isOther()) {
        throw new IOException("Linked paths are not supported.");
      }
    }
  }

  static String fingerprint(Path file) throws IOException {
    requireLocal(file);
    final BasicFileAttributes before =
        Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
    if (!before.isRegularFile()) {
      throw new IOException("Expected a regular file.");
    }
    try (final InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
      return before.fileKey() + " / " + before.creationTime() + " / " + before.lastModifiedTime()
          + " / " + before.size() + " bytes / SHA-256 " + digest(input);
    }
  }

  static String digest(InputStream input) throws IOException {
    final MessageDigest digest = sha256();
    new DigestInputStream(input, digest).transferTo(OutputStream.nullOutputStream());
    return HexFormat.of().formatHex(digest.digest());
  }

  public static String digest(byte[] bytes) {
    return HexFormat.of().formatHex(sha256().digest(bytes));
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (final NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}

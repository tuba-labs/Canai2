package org.tubalabs.canai.app.maintenance;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.tubalabs.canai.app.codebase.CodebaseExecutable;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Keep one release per pinned digest for offline inspection, including after a restart. */
record CodebaseArchive(Path runtime, String checksum, IoSupplier<byte[]> download) {
  static final int LIMIT = 64_000_000;

  Path file() {
    return runtime.resolve("codebase-releases").resolve(checksum + ".zip");
  }

  byte[] binary() throws IOException {
    try (final ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(read()))) {
      findBinary(zip);
      return zip.readAllBytes();
    }
  }

  String verifyInstalled(Path target) throws IOException {
    MaintenanceTarget.requireLocal(target);
    if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || !Files.isExecutable(target)) {
      throw new IOException("Missing Codebase Memory executable.");
    }
    final String expected;
    try (final ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(read()))) {
      findBinary(zip);
      expected = MaintenanceTarget.digest(zip);
    }
    try (final InputStream installed = Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS)) {
      if (!expected.equals(MaintenanceTarget.digest(installed))) {
        throw new IOException("Installed executable differs from the pinned release.");
      }
    }
    return "Canai checked the pinned Codebase Memory " + CodebaseExecutable.VERSION
        + " release on this server.\nArchive " + file() + "\nArchive SHA-256 " + checksum
        + "\nInstalled executable " + target
        + "\nMatching archive entry and installed executable SHA-256 " + expected;
  }

  private static void findBinary(ZipInputStream zip) throws IOException {
    for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
      if (!entry.isDirectory() && Path.of(entry.getName()).getFileName().toString()
          .equals(CodebaseExecutable.NAME)) {
        return;
      }
    }
    throw new IOException("Missing Codebase Memory executable.");
  }

  byte[] read() throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime);
    final Path path = file();
    if (files.regular(path)) {
      try (final InputStream input = files.input(path)) {
        final byte[] archive = input.readNBytes(LIMIT);
        if (matches(archive)) {
          return archive;
        }
      }
    }
    final byte[] archive = download.get();
    if (!matches(archive)) {
      throw new IOException("Codebase Memory release checksum mismatch.");
    }
    files.createDirectories(path.getParent());
    final Path staged = Files.createTempFile(path.getParent(), "release-", ".tmp");
    try {
      Files.write(staged, archive);
      Files.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(staged);
    }
    return archive;
  }

  private boolean matches(byte[] bytes) {
    return bytes.length < LIMIT && checksum.equals(MaintenanceTarget.digest(bytes));
  }
}

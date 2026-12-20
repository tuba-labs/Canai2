package org.tubalabs.canai.integration.node;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Extract only the private copy of an independently pinned, complete distribution. */
public final class NodeDistribution {
  private static final long MAX_BYTES = 100L * 1024 * 1024;

  private NodeDistribution() {
  }

  public static Optional<NodeTools> install(Path workspace, Path directory) throws IOException {
    final Optional<NodeRelease> release = NodeRelease.local();
    if (release.isEmpty()) {
      return Optional.empty();
    }
    final NodeRelease selected = release.get();
    final Path archive = directory.resolve(selected.archive());
    final RepositoryFiles files = new RepositoryFiles(workspace);
    final Path staged = workspace.resolve(selected.archive());
    if (!files.regular(staged) || files.fileAttributes(staged).size() > MAX_BYTES) {
      return Optional.empty();
    }
    try (final InputStream input = files.input(staged)) {
      if (!verifiedCopy(input, archive, selected.sha256())) {
        return Optional.empty();
      }
    }
    final String tar = File.separatorChar == '\\'
        ? Path.of(System.getenv("SystemRoot"), "System32", "tar.exe").toString()
        : Files.isExecutable(Path.of("/usr/bin/tar")) ? "/usr/bin/tar" : "/bin/tar";
    if (!NodeCommand.extract(directory, tar, selected.archive())) {
      throw new IOException("Could not extract the verified Node.js distribution.");
    }
    Files.delete(archive);
    return Optional.of(selected.tools(directory));
  }

  private static boolean verifiedCopy(InputStream input, Path archive, String expected)
      throws IOException {
    try {
      final MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (final DigestInputStream source = new DigestInputStream(input, digest);
           final OutputStream target = Files.newOutputStream(archive)) {
        final byte[] buffer = new byte[65536];
        long count = 0;
        for (int size; (size = source.read(buffer)) != -1; ) {
          count += size;
          if (count > MAX_BYTES) {
            return false;
          }
          target.write(buffer, 0, size);
        }
      }
      return HexFormat.of().formatHex(digest.digest()).equals(expected);
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

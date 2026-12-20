package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import org.springframework.core.io.ClassPathResource;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Never run agent-written code with Canai's privileges. Only copy pinned release bytes. */
final class MatrixSdkFiles {
  private static final int MAX_BYTES = 32 * 1024 * 1024;
  private final Properties hashes = new Properties();

  MatrixSdkFiles() throws IOException {
    try (final InputStream input =
        new ClassPathResource("matrix/sdk-sha256.properties").getInputStream()) {
      hashes.load(input);
    }
  }

  boolean copy(Path workspace, Path candidate) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(workspace);
    final Path module = workspace.resolve("node_modules/@matrix-org/matrix-sdk-crypto-nodejs");
    final List<String> binaries = new ArrayList<>();
    for (final String name : hashes.stringPropertyNames()) {
      if (name.endsWith(".node") && files.regular(module.resolve(name))) {
        binaries.add(name);
      }
    }
    if (binaries.size() != 1) {
      return false;
    }
    for (final String name : List.of("package.json", "index.js", "LICENSE", binaries.getFirst())) {
      final Path file = module.resolve(name);
      if (!files.regular(file)) {
        return false;
      }
      try (final InputStream input = files.input(file)) {
        final byte[] bytes = input.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES || !hashes.getProperty(name).equals(digest(bytes))) {
          return false;
        }
        Files.write(candidate.resolve(name), bytes, StandardOpenOption.CREATE_NEW);
      }
    }
    return true;
  }

  private static String digest(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

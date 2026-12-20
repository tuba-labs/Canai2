package org.tubalabs.canai.integration.notification.matrix.trixnity;

import java.util.Optional;

/** Checks the bundled driver on demand, without a homeserver or a stored device. */
public final class MatrixEncryption {
  public Optional<String> check() {
    try {
      new TrixnityBot().verifyEncryption();
      return Optional.empty();
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return Optional.of("Matrix encryption check interrupted. Retry the check.");
    } catch (Exception | LinkageError unavailable) {
      // Loader exceptions can contain private paths and system properties.
      return Optional.of("Matrix encryption unavailable. Check the Canai JAR and JVM platform "
          + "(verified on Windows x64 and Linux x64 with glibc). Set -Djava.io.tmpdir to a "
          + "private, writable directory that permits native libraries, then retry.");
    }
  }
}

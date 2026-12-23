package org.tubalabs.canai.app.maintenance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.codebase.CodebaseExecutable;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;

@Component
@RequiredArgsConstructor
class CodebaseInstaller {
  private final CodebaseDistribution distribution;
  private final CodebaseExecutable executable;

  MaintenanceOperation plan(boolean rework) throws IOException {
    final Path target = executable.destination();
    MaintenanceTarget.requireLocal(target.getParent().getParent());
    if (Files.exists(target.getParent(), LinkOption.NOFOLLOW_LINKS)) {
      MaintenanceTarget.requireLocal(target.getParent());
    }
    if (!Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
      if (!rework) {
        throw new IOException("Codebase Memory already exists or is inaccessible.");
      }
      return new MaintenanceOperation(Scope.READ_ONLY, target,
          MaintenanceTarget.fingerprint(target));
    }
    final Path cache = distribution.archive().file();
    MaintenanceTarget.requireLocal(cache.getParent().getParent());
    if (Files.exists(cache.getParent(), LinkOption.NOFOLLOW_LINKS)) {
      MaintenanceTarget.requireLocal(cache.getParent());
    }
    if (!Files.notExists(cache, LinkOption.NOFOLLOW_LINKS)) {
      MaintenanceTarget.requireLocal(cache);
      if (!Files.isRegularFile(cache, LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("Expected a regular release archive.");
      }
    }
    requireWritable(target.getParent());
    requireWritable(cache.getParent());
    // The cache filename includes the pinned archive digest.
    return new MaintenanceOperation(Scope.CODEBASE_MEMORY, target, cache.toString());
  }

  private static void requireWritable(Path directory) throws IOException {
    if (!Files.isWritable(Files.exists(directory) ? directory : directory.getParent())) {
      throw new IOException("Current user needs write access to the cache and install location.");
    }
  }

  String install(Path target) throws IOException {
    final byte[] binary = distribution.archive().binary();
    if (!plan(false).target().equals(target) || Thread.currentThread().isInterrupted()) {
      throw new IOException("Installation interrupted or destination changed.");
    }
    final Path directory = Files.createDirectories(target.getParent());
    MaintenanceTarget.requireLocal(directory);
    final Path staged = Files.createTempFile(directory, "verify-", ".exe");
    try {
      Files.write(staged, binary);
      if (!Arrays.equals(binary, Files.readAllBytes(staged))
          || !staged.toFile().setExecutable(true, true)) {
        throw new IOException("Codebase Memory executable failed verification.");
      }
      verify(staged);
      Files.move(staged, target);
      if (!Arrays.equals(binary, Files.readAllBytes(target)) || !Files.isExecutable(target)) {
        throw new IOException("Installed executable differs from the verified release.");
      }
      return "Installed and verified Codebase Memory " + CodebaseExecutable.VERSION + " at "
          + target + ". PATH and agent configuration unchanged.";
    } finally {
      Files.deleteIfExists(staged);
    }
  }

  String verifyInstalled() throws IOException {
    return distribution.archive().verifyInstalled(executable.destination());
  }

  private static void verify(Path file) throws IOException {
    final Process process = new ProcessBuilder(file.toString(), "--version")
        .directory(file.getParent().toFile()).redirectErrorStream(true).start();
    try {
      if (!process.waitFor(15, TimeUnit.SECONDS) || process.exitValue() != 0
          || !new String(process.getInputStream().readNBytes(512), StandardCharsets.UTF_8)
              .strip().equals("codebase-memory-mcp " + CodebaseExecutable.VERSION)) {
        throw new IOException("Unexpected Codebase Memory version.");
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Verification interrupted.", interrupted);
    } finally {
      process.destroyForcibly();
    }
  }
}

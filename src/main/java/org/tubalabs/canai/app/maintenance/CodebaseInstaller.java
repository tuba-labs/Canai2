package org.tubalabs.canai.app.maintenance;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
    final boolean exists = Files.exists(target.getParent(), LinkOption.NOFOLLOW_LINKS);
    if (exists) {
      MaintenanceTarget.requireLocal(target.getParent());
    }
    if (!Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
      if (!rework) {
        throw new IOException("Codebase Memory already exists or is inaccessible.");
      }
      return new MaintenanceOperation(Scope.READ_ONLY, target,
          MaintenanceTarget.fingerprint(target));
    }
    return new MaintenanceOperation(Scope.CODEBASE_MEMORY, target, CodebaseDistribution.sha256());
  }

  String install(Path target) throws IOException {
    final byte[] binary = binary(distribution.download());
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

  static byte[] binary(byte[] archive) throws IOException {
    try (final ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
        if (!entry.isDirectory() && Path.of(entry.getName()).getFileName().toString()
            .equals(CodebaseExecutable.NAME)) {
          return zip.readAllBytes();
        }
      }
    }
    throw new IOException("Missing Codebase Memory executable.");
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

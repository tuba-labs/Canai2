package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MavenInstaller {
  private final MavenDistribution distribution;

  Path location(boolean machine) throws IOException {
    final Path directory = machine ? machineDirectory() : Path.of(System.getProperty("user.home"));
    MaintenanceTarget.requireLocal(directory);
    return directory.resolve(MavenDistribution.NAME);
  }

  Path destination(boolean machine) throws IOException {
    final Path target = location(machine);
    if (!Files.notExists(target, NOFOLLOW_LINKS)) {
      throw new IOException("Install directory already present or inaccessible.");
    }
    return target;
  }

  private static Path machineDirectory() {
    return java.io.File.separatorChar == '\\' ? Path.of("C:\\Program Files") : Path.of("/opt");
  }

  String install(Path target, boolean machine) throws IOException {
    final byte[] archive = distribution.download();
    if (!target.equals(destination(machine))) {
      throw new IOException("Installation directory changed.");
    }
    Files.createDirectory(target);
    int files = 0;
    try (final ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
      for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
        final Path output = target.getParent().resolve(entry.getName()).normalize();
        if (!output.startsWith(target) || Thread.currentThread().isInterrupted()) {
          throw new IOException("Installation stopped.");
        }
        if (!entry.isDirectory()) {
          Files.createDirectories(output.getParent());
          MaintenanceTarget.requireLocal(output.getParent());
          final byte[] content = zip.readAllBytes();
          Files.write(output, content, CREATE_NEW);
          if (!Arrays.equals(content, Files.readAllBytes(output))) {
            throw new IOException("Installed file differs from distribution.");
          }
          files++;
        }
      }
    }
    final Path launcher = target.resolve("bin/mvn");
    if (!Files.isRegularFile(target.resolve("bin/mvn.cmd"), NOFOLLOW_LINKS)
        || !Files.isRegularFile(launcher, NOFOLLOW_LINKS)
        || java.io.File.separatorChar == '/' && !launcher.toFile().setExecutable(true, !machine)) {
      throw new IOException("Missing Maven launcher.");
    }
    return "Installed Apache Maven 3.9.11 at " + target + ". Verified " + files
        + " files against the pinned archive and checked launchers. PATH unchanged.";
  }
}

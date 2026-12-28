package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.tubalabs.canai.integration.path.BlenderRelease;
import org.tubalabs.canai.tools.RepositoryFiles;

record BlenderArchive(BlenderRelease release, Path staging) {
  Path extract(Path archive) throws IOException {
    if (release == BlenderRelease.LINUX_X64) {
      untar(archive);
    } else {
      unzip(archive);
    }
    final Path launcher = release.launcher(staging);
    MaintenanceTarget.requireLocal(launcher);
    if (!Files.isRegularFile(launcher, NOFOLLOW_LINKS) || Files.size(launcher) == 0
        || release == BlenderRelease.LINUX_X64 && !Files.isExecutable(launcher)) {
      throw new IOException("Missing Blender launcher.");
    }
    return launcher;
  }

  private void unzip(Path archive) throws IOException {
    final Path root = Files.createDirectory(staging.resolve(release.directory()));
    final RepositoryFiles files = new RepositoryFiles(root);
    try (final InputStream input = Files.newInputStream(archive, NOFOLLOW_LINKS);
         final ZipInputStream zip = new ZipInputStream(new BufferedInputStream(input))) {
      for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
        final Path name = Path.of(entry.getName());
        final Path output = staging.resolve(name);
        if (name.getRoot() != null || !output.startsWith(root) || !output.equals(output.normalize())
            || Thread.currentThread().isInterrupted()) {
          throw new IOException("Blender extraction stopped.");
        }
        if (entry.isDirectory()) {
          files.createDirectories(output);
        } else {
          files.createDirectories(output.getParent());
          Files.copy(zip, output);
        }
      }
    }
  }

  // Preserve the Linux bundle's relative library symlinks and executable bits.
  private void untar(Path archive) throws IOException {
    final ProcessBuilder builder = new ProcessBuilder("/usr/bin/tar", "--extract", "--xz",
        "--no-same-owner", "--file", archive.toString(), "--", release.directory())
        .directory(staging.toFile()).redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD);
    builder.environment().clear();
    builder.environment().put("PATH", "/usr/bin:/bin");
    final Process process = builder.start();
    try {
      if (!process.waitFor(5, TimeUnit.MINUTES) || process.exitValue() != 0) {
        throw new IOException("Blender extraction failed.");
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Blender extraction interrupted.", interrupted);
    } finally {
      process.destroyForcibly();
    }
  }
}

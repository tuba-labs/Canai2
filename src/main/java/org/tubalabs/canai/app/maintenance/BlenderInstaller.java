package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.integration.path.BlenderRelease;

@Component
@RequiredArgsConstructor
class BlenderInstaller {
  private final BlenderDistribution distribution;
  private final Path home;
  private final Optional<BlenderRelease> platform;

  @Autowired
  BlenderInstaller(BlenderDistribution distribution, @Value("${user.home}") String userHome) {
    this(distribution, Path.of(userHome), BlenderRelease.current());
  }

  MaintenanceOperation plan(boolean rework) throws IOException {
    final BlenderRelease release = platform.orElseThrow(() ->
        new IOException("Blender requires Windows x64, Windows Arm64 or Linux x64."));
    MaintenanceTarget.requireLocal(home);
    final Path target = home.resolve(release.directory());
    if (!Files.notExists(target, NOFOLLOW_LINKS)) {
      if (rework) {
        final Path launcher = release.launcher(home);
        return new MaintenanceOperation(Scope.READ_ONLY, launcher,
            MaintenanceTarget.fingerprint(launcher));
      }
      throw new IOException("Blender installation directory already present or inaccessible.");
    }
    if (!Files.isWritable(home) || release == BlenderRelease.LINUX_X64
        && (!Files.isExecutable(Path.of("/usr/bin/tar"))
        || !Files.isExecutable(Path.of("/usr/bin/xz")))) {
      throw new IOException("Check home directory access and Linux tar and xz availability.");
    }
    return new MaintenanceOperation(Scope.BLENDER, target,
        release.url() + "\nSHA-256 " + release.sha256());
  }

  String install(MaintenanceOperation approved) throws IOException {
    final BlenderRelease release = platform.orElseThrow();
    final Path staging = Files.createTempDirectory(home, ".canai-blender-");
    try {
      MaintenanceTarget.requireLocal(staging);
      final Path archive = staging.resolve("release");
      distribution.download(release, archive);
      final Path staged = new BlenderArchive(release, staging).extract(archive);
      final String digest;
      try (final InputStream input = Files.newInputStream(staged, NOFOLLOW_LINKS)) {
        digest = MaintenanceTarget.digest(input);
      }
      if (!approved.equals(plan(false)) || Thread.currentThread().isInterrupted()) {
        throw new IOException("Blender installation interrupted or destination changed.");
      }
      Files.move(staged.getParent(), approved.target());
      final Path launcher = release.launcher(home);
      MaintenanceTarget.requireLocal(launcher);
      BlenderDistribution.verify(launcher, digest);
      return "Installed Blender " + BlenderRelease.VERSION + " for the current user."
          + "\nVerified archive SHA-256 " + release.sha256()
          + "\nInstalled launcher " + launcher + "\nMatching launcher SHA-256 " + digest
          + "\nPATH unchanged.";
    } finally {
      FileSystemUtils.deleteRecursively(staging);
    }
  }
}

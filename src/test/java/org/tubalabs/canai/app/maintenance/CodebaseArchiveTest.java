package org.tubalabs.canai.app.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.codebase.CodebaseExecutable;

class CodebaseArchiveTest {
  private static final byte[] BINARY = {1, 2, 3, 4};

  @TempDir
  Path home;

  @Test
  void verifiesAnExistingInstallationAndReusesThePinnedReleaseOffline() throws IOException {
    final byte[] zip = release();
    final String pin = MaintenanceTarget.digest(zip);
    final CodebaseArchive archive = new CodebaseArchive(home, pin, () -> zip);
    final Path target = installed();
    final CodebaseExecutable executable = mock(CodebaseExecutable.class);
    when(executable.destination()).thenReturn(target);
    final CodebaseDistribution distribution = mock(CodebaseDistribution.class);
    when(distribution.archive()).thenReturn(archive);
    final CodebaseInstaller installer = new CodebaseInstaller(distribution, executable);
    final String original = MaintenanceTarget.fingerprint(target);
    assertThat(installer.verifyInstalled()).contains(pin, archive.file().toString(),
        target.toString(), MaintenanceTarget.digest(BINARY));
    final CodebaseArchive offline = new CodebaseArchive(home, pin, () -> {
      throw new IOException("Offline");
    });
    assertThat(offline.binary()).isEqualTo(BINARY);
    assertThat(offline.verifyInstalled(target)).contains(pin);
    assertThat(MaintenanceTarget.fingerprint(target)).isEqualTo(original);
    Files.writeString(target, "changed");
    assertThatThrownBy(() -> offline.verifyInstalled(target)).isInstanceOf(IOException.class)
        .hasMessageContaining("differs");
    assertThat(target).hasContent("changed");
  }

  @Test
  void checksBothCachedAndDownloadedBytesBeforeUsingThem() throws IOException {
    final byte[] zip = release();
    final String pin = MaintenanceTarget.digest(zip);
    final CodebaseArchive damaged = new CodebaseArchive(home, pin, () -> BINARY);
    assertThatThrownBy(damaged::binary).isInstanceOf(IOException.class)
        .hasMessageContaining("checksum");
    assertThat(damaged.file()).doesNotExist();
    final CodebaseArchive good = new CodebaseArchive(home, pin, () -> zip);
    assertThat(good.binary()).isEqualTo(BINARY);
    Files.writeString(good.file(), "invalid");
    assertThatThrownBy(damaged::binary).isInstanceOf(IOException.class)
        .hasMessageContaining("checksum");
    assertThat(good.binary()).isEqualTo(BINARY);
    assertThat(good.file()).hasBinaryContent(zip);
  }

  @Test
  void missingInstallationCannotTriggerADownloadOrInstall() {
    final CodebaseArchive archive = new CodebaseArchive(home, "missing", () -> {
      throw new AssertionError("Unexpected download");
    });
    final Path target = home.resolve(CodebaseExecutable.NAME);
    assertThatThrownBy(() -> archive.verifyInstalled(target)).isInstanceOf(IOException.class);
    assertThat(target).doesNotExist();
  }

  private Path installed() throws IOException {
    final Path target = Files.write(home.resolve(CodebaseExecutable.NAME), BINARY);
    assertThat(target.toFile().setExecutable(true, true)).isTrue();
    return target;
  }

  private static byte[] release() throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final ZipOutputStream zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("bin/" + CodebaseExecutable.NAME));
      zip.write(BINARY);
      zip.closeEntry();
    }
    return bytes.toByteArray();
  }
}

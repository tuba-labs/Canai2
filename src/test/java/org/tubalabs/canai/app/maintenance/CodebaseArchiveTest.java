package org.tubalabs.canai.app.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;
import org.tubalabs.canai.app.codebase.CodebaseExecutable;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;

class CodebaseArchiveTest {
  private static final byte[] BINARY = {1, 2, 3, 4};

  @TempDir
  Path home;

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void oneReleaseCoversInstallationAndVerification(boolean correctVersion) throws Exception {
    final byte[] zip = release();
    final AtomicInteger downloads = new AtomicInteger();
    final CodebaseArchive archive = new CodebaseArchive(home, MaintenanceTarget.digest(zip), () -> {
      downloads.incrementAndGet();
      return zip;
    });
    final Path target = home.resolve("installation").resolve(CodebaseExecutable.NAME);
    final CodebaseExecutable executable = mock(CodebaseExecutable.class);
    when(executable.destination()).thenReturn(target);
    final CodebaseDistribution distribution = mock(CodebaseDistribution.class);
    when(distribution.archive()).thenReturn(archive);
    final MaintenanceOperations operations = new MaintenanceOperations(null, null,
        new CodebaseInstaller(distribution, executable), null);
    final Maintenance request = new Maintenance(Scope.CODEBASE_MEMORY, "");
    final MaintenanceOperation plan = operations.inspect(home, request, false);
    assertThat(plan.describe()).contains(CodebaseExecutable.VERSION, "bundled CBM Lens",
        "No separate packages", "https://github.com/DeusData/", CodebaseDistribution.asset(),
        CodebaseDistribution.sha256(), archive.file().toString(), target.toString(),
        "Current user. No elevation.", "--version", "automatic indexing stay unchanged");
    assertThat(target.getParent()).doesNotExist();
    assertThat(archive.file()).doesNotExist();
    assertThat(downloads).hasValue(0);
    final Process process = mock(Process.class);
    when(process.waitFor(15, TimeUnit.SECONDS)).thenReturn(true);
    final String version = "codebase-memory-mcp "
        + (correctVersion ? CodebaseExecutable.VERSION : "0.0.0");
    when(process.getInputStream()).thenReturn(
        new ByteArrayInputStream(version.getBytes(StandardCharsets.UTF_8)));
    try (final MockedConstruction<ProcessBuilder> builders = mockConstruction(ProcessBuilder.class,
        withSettings().defaultAnswer(RETURNS_SELF), (builder, context) -> {
          assertThat((String[]) context.arguments().getFirst()).endsWith("--version");
          when(builder.start()).thenReturn(process);
        })) {
      if (correctVersion) {
        assertThat(operations.execute(home, request, plan)).contains("Installed and verified");
        assertThat(target).hasBinaryContent(BINARY);
        assertThat(operations.verifyCodebaseInstallation())
            .contains(MaintenanceTarget.digest(BINARY));
        assertThatThrownBy(() -> operations.execute(home, request, plan))
            .isInstanceOf(IOException.class);
      } else {
        assertThatThrownBy(() -> operations.execute(home, request, plan))
            .isInstanceOf(IOException.class).hasMessageContaining("version");
        assertThat(target).doesNotExist();
      }
      assertThat(builders.constructed()).hasSize(1);
      verify(process).destroyForcibly();
    }
    assertThat(downloads).hasValue(1);
    assertThat(archive.file()).hasBinaryContent(zip);
    try (final Stream<Path> files = Files.walk(home)) {
      assertThat(files.filter(Files::isRegularFile).toList()).containsExactlyInAnyOrderElementsOf(
          correctVersion ? List.of(archive.file(), target) : List.of(archive.file()));
    }
  }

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

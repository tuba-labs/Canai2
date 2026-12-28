package org.tubalabs.canai.app.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenancePlan;
import org.tubalabs.canai.integration.path.BlenderRelease;

class BlenderInstallerTest {
  private static final BlenderRelease RELEASE = BlenderRelease.WINDOWS_X64;
  private static final Maintenance REQUEST = new Maintenance(Scope.BLENDER, "");
  private static final byte[] BINARY = {1, 2, 3};
  private final BlenderDistribution distribution = mock(BlenderDistribution.class);
  @TempDir
  Path home;

  private MaintenanceOperations operations() {
    return new MaintenanceOperations(null, null, null,
        new BlenderInstaller(distribution, home, Optional.of(RELEASE)));
  }

  @Test
  void stagesOnlyTheApprovedBuildAndRechecksWithoutReinstalling() throws IOException {
    final MaintenanceOperations operations = operations();
    final MaintenanceOperation plan = operations.inspect(home, REQUEST, false);
    assertThat(plan.describe()).contains("INSTALL_BLENDER", "Blender 5.2.6", RELEASE.url(),
        RELEASE.sha256(), plan.target().toString(), "No elevation", "PATH stays unchanged");
    assertThatThrownBy(() -> plan.review(new MaintenancePlan("planned", "INSTALL_MAVEN",
        "x", "x", "x"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> operations.execute(home, REQUEST,
        new MaintenanceOperation(Scope.BLENDER, home.resolve("other"), plan.fingerprint())))
        .isInstanceOf(IOException.class);
    assertThat(home).isEmptyDirectory();
    verifyNoInteractions(distribution);
    provide("blender.exe", "5.2/scripts/example.py");
    assertThat(operations.execute(home, REQUEST, plan)).contains(RELEASE.launcher(home).toString(),
        MaintenanceTarget.digest(BINARY), RELEASE.sha256());
    assertThat(home).isDirectoryContaining(path -> path.equals(plan.target()));
    assertThat(RELEASE.launcher(home)).hasBinaryContent(BINARY);
    assertThat(plan.target().resolve("5.2/scripts/example.py")).hasBinaryContent(BINARY);
    assertThatThrownBy(() -> operations.execute(home, REQUEST, plan))
        .isInstanceOf(IOException.class);
    final MaintenanceOperation check = operations.inspect(home, REQUEST, true);
    assertThat(check.scope()).isEqualTo(Scope.READ_ONLY);
    assertThat(operations.execute(home, REQUEST, check)).contains(MaintenanceTarget.digest(BINARY));
    Files.writeString(RELEASE.launcher(home), "changed");
    assertThatThrownBy(() -> operations.execute(home, REQUEST, check))
        .isInstanceOf(IOException.class);
    verify(distribution).download(eq(RELEASE), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"scripts/only.py", "../../escape", "../other"})
  void neverPublishesAnIncompleteOrEscapingArchive(String name) throws IOException {
    final MaintenanceOperations operations = operations();
    final MaintenanceOperation plan = operations.inspect(home, REQUEST, false);
    provide(name);
    assertThatThrownBy(() -> operations.execute(home, REQUEST, plan))
        .isInstanceOf(IOException.class);
    assertThat(home).isEmptyDirectory();
  }

  @Test
  void rejectsUnpinnedDownloadsUnsupportedPlatformsAndCustomPaths() throws IOException {
    final Path archive = Files.write(home.resolve("release"), BINARY);
    BlenderDistribution.verify(archive, MaintenanceTarget.digest(BINARY));
    assertThatThrownBy(() -> BlenderDistribution.verify(archive, RELEASE.sha256()))
        .isInstanceOf(IOException.class).hasMessageContaining("checksum");
    assertThatThrownBy(() -> new BlenderInstaller(distribution, home, Optional.empty()).plan(false))
        .isInstanceOf(IOException.class);
    assertThatThrownBy(() -> new Maintenance(Scope.BLENDER, "custom.exe"))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(distribution);
  }

  private void provide(String... names) throws IOException {
    doAnswer(call -> {
      final Path file = call.getArgument(1);
      try (final ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
        for (final String name : names) {
          zip.putNextEntry(new ZipEntry(RELEASE.directory() + "/" + name));
          zip.write(BINARY);
          zip.closeEntry();
        }
      }
      return null;
    }).when(distribution).download(eq(RELEASE), any());
  }
}

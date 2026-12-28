package org.tubalabs.canai.app.maintenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.MaintenancePlan;

class MaintenanceOperationsTest {
  @TempDir
  Path home;

  @Test
  void checksArchiveIntegrityAndInstallsOnlyIntoANewDirectory() throws IOException {
    final byte[] bytes = fixture();
    assertThatThrownBy(() -> MavenDistribution.verified(bytes)).isInstanceOf(IOException.class);
    final MavenDistribution provider = mock(MavenDistribution.class);
    when(provider.download()).thenReturn(bytes);
    final Path directory = home.resolve(MavenDistribution.NAME);
    final MavenInstaller installer = spy(new MavenInstaller(provider));
    doReturn(directory).when(installer).destination(false);
    doReturn(directory).when(installer).location(false);
    final MaintenanceOperations operations = new MaintenanceOperations(
        new CanaiRuntimeDirectory(home.toString(), ""), installer, null, null);
    final Maintenance request = new Maintenance(Scope.HOST, "");
    final MaintenanceOperation approved = operations.inspect(home, request, false);
    assertThat(approved.describe()).contains("Apache Maven 3.9.11", "current user",
        MavenDistribution.SHA256, MavenDistribution.URL, directory.toString());
    assertThatThrownBy(() -> approved.review(new MaintenancePlan("planned", "DELETE_FILE", "x",
        "x", "x"))).isInstanceOf(IllegalArgumentException.class);
    assertThat(operations.execute(home, request, approved)).contains("Verified 2 files");
    assertThat(directory.resolve("bin/mvn.cmd")).exists();
    final MaintenanceOperation check = operations.inspect(home, request, true);
    assertThat(check.scope()).isEqualTo(Scope.READ_ONLY);
    assertThat(operations.execute(home, request, check)).contains("Installation directory present");
    assertThatThrownBy(() -> operations.execute(home, request, approved))
        .isInstanceOf(IOException.class);
  }

  @Test
  void refusesDirectoriesGitWorkAndTargetSubstitution() throws IOException {
    final MaintenanceOperations operations = new MaintenanceOperations(
        new CanaiRuntimeDirectory(home.toString(), ""), null, null, null);
    final Path repo = Files.createDirectory(home.resolve("repo"));
    final Path file = Files.writeString(repo.resolve("tracked.txt"), "source");
    final Path other = Files.writeString(home.resolve("other"), "data");
    assertThatThrownBy(() -> operations.inspect(repo,
        new Maintenance(Scope.LOCAL_FILESYSTEM, file.toString()), false))
        .isInstanceOf(IOException.class);
    assertThatThrownBy(() -> operations.inspect(repo,
        new Maintenance(Scope.LOCAL_FILESYSTEM, home.toString()), false))
        .isInstanceOf(IOException.class);
    final Maintenance checksum = new Maintenance(Scope.REPOSITORY, "tracked.txt");
    final MaintenanceOperation approved = operations.inspect(repo, checksum, false);
    assertThatThrownBy(() -> operations.execute(repo,
        new Maintenance(Scope.LOCAL_FILESYSTEM, other.toString()), approved))
        .isInstanceOf(IOException.class);
    assertThat(operations.execute(repo, checksum, approved)).contains("SHA-256");
    assertThat(other).hasContent("data");
    assertThat(file).hasContent("source");
  }

  private static byte[] fixture() throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (final ZipOutputStream zip = new ZipOutputStream(bytes)) {
      for (final String name : List.of("mvn", "mvn.cmd")) {
        zip.putNextEntry(new ZipEntry(MavenDistribution.NAME + "/bin/" + name));
        zip.write(1);
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }
}

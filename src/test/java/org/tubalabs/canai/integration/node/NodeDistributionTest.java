package org.tubalabs.canai.integration.node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NodeDistributionTest {
  @Test
  void needsBothACompatibleExecutableAndWorkingNpm(@TempDir Path dir) throws IOException {
    final NodeCommand command = mock(NodeCommand.class);
    final LocalNodeProbe probe = new LocalNodeProbe(command);
    final Path bin = Files.createDirectory(dir.resolve("bin")).toRealPath();
    assertThat(probe.find(List.of(bin), dir)).isEmpty();
    final boolean windows = File.separatorChar == '\\';
    final Path node = Files.createFile(bin.resolve(windows ? "node.exe" : "node"));
    assertThat(node.toFile().setExecutable(true)).isTrue();
    assertThat(probe.find(List.of(bin), dir)).isEmpty();
    verifyNoInteractions(command);
    final Path npm = Files.createDirectories(windows
        ? bin.resolve("node_modules/npm/bin") : dir.resolve("lib/node_modules/npm/bin"));
    final Path cli = Files.createFile(npm.resolve("npm-cli.js")).toRealPath();
    when(command.compatible(dir, 24, node.toString(), "--version")).thenReturn(false, true);
    when(command.compatible(dir, 1, node.toString(), cli.toString(), "--version"))
        .thenReturn(false, true);
    assertThat(probe.find(List.of(bin), dir)).isEmpty();
    assertThat(probe.find(List.of(bin), dir)).isEmpty();
    assertThat(probe.find(List.of(bin), dir)).contains(new NodeTools(node, cli));
  }

  @Test
  void rejectsAnUntrustedArchiveAndAgentChecksumBeforeExtraction(@TempDir Path workspace,
      @TempDir Path managed) throws IOException {
    final NodeRelease release = NodeRelease.local().orElseThrow();
    assertThat(release.url()).startsWith("https://nodejs.org/dist/v24.")
        .endsWith("/" + release.archive());
    assertThat(release.sha256()).matches("[0-9a-f]{64}");
    Files.writeString(workspace.resolve(release.archive()), "untrusted");
    Files.writeString(workspace.resolve("SHASUMS256.txt"), "agent supplied");
    assertThat(NodeDistribution.install(workspace, managed)).isEmpty();
    assertThat(release.tools(managed).executable()).doesNotExist();
  }
}

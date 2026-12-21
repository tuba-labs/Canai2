package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;

class DeploymentLauncherTest {
  @Test
  void bindsOnlyTheNamedBoardBranchRepositoryAndRunningInstance(@TempDir Path state)
      throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "abc", null);
    final RestartAdmission admission = new RestartAdmission();
    final DeploymentLauncher launcher = new DeploymentLauncher("demo", state.toString(),
        new ObjectMapper(), admission);
    final String commit = "b".repeat(40);
    final String receipt = """
        {"instance":"%s","board":"demo","branch":"test","commit":"%s","id":1,
        "origin":"BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"}
        """;
    Files.writeString(state.resolve("running.json"),
        receipt.formatted(UUID.randomUUID(), commit));
    assertThat(launcher.confirmed(board, "test")).isEmpty();
    Files.writeString(state.resolve("running.json"),
        receipt.formatted(admission.status().instance(), commit));
    assertThat(launcher.confirmed(board, "test")).contains(commit);
    assertThat(launcher.confirmed(board, "main")).isEmpty();
    assertThat(launcher.confirmed(board.toBuilder().gitPath("other").build(), "test")).isEmpty();
    final List<String> legacy = List.of("powershell", "-File",
        state.resolve("restart-test.ps1").toString());
    assertThat(launcher.launchesCanai(legacy)).isTrue();
    assertThat(launcher.replaces(board, legacy)).isTrue();
    assertThat(launcher.replaces(board.toBuilder().id("other").build(), legacy)).isFalse();
    assertThat(launcher.replaces(board, List.of("powershell", "-File", "other.ps1"))).isFalse();
  }
}

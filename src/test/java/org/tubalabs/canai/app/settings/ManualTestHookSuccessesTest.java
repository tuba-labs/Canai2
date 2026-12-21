package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.tools.RepositoryYaml;

class ManualTestHookSuccessesTest {
  @TempDir
  Path directory;

  @Test
  void reloadsOnlyTheLatestSuccessForEachBoardAndBranch() throws IOException {
    final BoardBaseDbo first = new BoardBaseDbo("first", "First", "local", null);
    final BoardBaseDbo second = new BoardBaseDbo("second", "Second", "local", null);
    final ManualTestHookSuccesses hooks = open();
    final String branch = "test/team";
    assertThat(hooks.latest(first, branch)).isEmpty();
    hooks.record(first, branch, "a".repeat(40));
    assertThat(hooks.latest(second, branch)).isEmpty();
    assertThat(hooks.latest(first, "test/Team")).isEmpty();
    hooks.record(second, branch, "b".repeat(40));
    hooks.record(first, "test/Team", "c".repeat(40));
    hooks.record(first, branch, "d".repeat(40));
    hooks.record(first, branch, "invalid");

    final ManualTestHookSuccesses restarted = open();
    assertThat(restarted.latest(first, branch))
        .contains(new ManualTestHookSuccessDbo(branch, "d".repeat(40)));
    assertThat(restarted.latest(second, branch))
        .contains(new ManualTestHookSuccessDbo(branch, "b".repeat(40)));
    assertThat(restarted.latest(first, "test/Team"))
        .contains(new ManualTestHookSuccessDbo("test/Team", "c".repeat(40)));
  }

  private ManualTestHookSuccesses open() {
    return new ManualTestHookSuccesses(registrations(new CanaiRuntimeDirectory("",
        directory.toString())), new YamlSettingsStore(RepositoryYaml.builder().build()), event -> {});
  }
}

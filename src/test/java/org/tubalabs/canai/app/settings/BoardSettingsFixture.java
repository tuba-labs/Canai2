package org.tubalabs.canai.app.settings;

import static org.mockito.Mockito.mock;

import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.tools.RepositoryYaml;

public final class BoardSettingsFixture {
  private BoardSettingsFixture() {
  }

  public static BoardSettingsManager createSettings(CanaiRuntimeDirectory runtime,
      BoardBaseService boards, HarnessRegistry harnesses) {
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    final BlogSettingsStore blogs = new BlogSettingsStore(boards, yaml);
    return new BoardSettingsManager(new BoardSettingsStore(runtime, boards, yaml, blogs), blogs,
        new BoardSettingsResolver(new BoardEngineSettings(harnesses)), event -> {});
  }

  public static HookProblems hookProblems(CanaiRuntimeDirectory runtime) {
    return new HookProblems(runtime, new YamlSettingsStore(RepositoryYaml.builder().build()),
        event -> {});
  }

  public static BoardHookSettings createHookSettings(BoardBaseService boards) {
    return new BoardHookSettings(boards, new YamlSettingsStore(RepositoryYaml.builder().build()),
        mock(DeploymentLauncher.class), event -> {});
  }
}

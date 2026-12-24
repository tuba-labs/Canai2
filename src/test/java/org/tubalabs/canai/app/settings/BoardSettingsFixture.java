package org.tubalabs.canai.app.settings;

import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.util.List;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.tools.RepositoryYaml;

public final class BoardSettingsFixture {
  private static final PromptCatalog CATALOG;

  static {
    try {
      CATALOG = new PromptCatalog(List.of(
          new PromptDefinition(PromptType.CATEGORY_CHECK, ReplyKind.CATEGORY)));
    } catch (final IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private BoardSettingsFixture() {
  }

  public static BoardSettingsManager createSettings(CanaiRuntimeDirectory runtime,
      BoardBaseService boards, HarnessRegistry harnesses) {
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    final BlogSettingsStore blogs = new BlogSettingsStore(boards, yaml);
    final BoardSettingsResolver resolver =
        new BoardSettingsResolver(new BoardEngineSettings(harnesses));
    final BoardConfigurations configs = new BoardConfigurations(boards,
        new ConfigurationCodec(resolver, blogs, CATALOG));
    return new BoardSettingsManager(new BoardSettingsStore(runtime, boards, yaml, blogs, configs),
        blogs, resolver, event -> {});
  }

  public static BoardConfigurations configurations(BoardBaseService boards) {
    final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
    return new BoardConfigurations(boards, new ConfigurationCodec(
        new BoardSettingsResolver(new BoardEngineSettings(new HarnessRegistry(List.of()))),
        new BlogSettingsStore(boards, yaml), CATALOG));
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

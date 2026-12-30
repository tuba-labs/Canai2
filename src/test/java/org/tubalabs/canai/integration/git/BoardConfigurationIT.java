package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsFixture;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.app.settings.appearance.BoardTheme;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.prompts.BoardPromptService;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class BoardConfigurationIT {
  private static final PromptType TYPE = PromptType.CATEGORY_CHECK;
  private final BoardHistory history = new GitBoardHistory();

  @Test
  void reconnectsAndResetsWithoutTouchingSourceRefs(@TempDir Path home) throws IOException {
    final Path server = Files.createDirectory(home.resolve("remote"));
    run(server, "init", "-b", "main").require("Initialize disposable repository");
    final Path trap = Files.createDirectories(server.resolve(".canai/prompts"));
    Files.writeString(trap.resolve(TYPE.filename()), "Untrusted source");
    run(server, "add", ".").require("Stage source fixture");
    run(server, "-c", "user.name=Fixture", "-c", "user.email=test@localhost",
        "commit", "-m", "Source").require("Save source fixture");
    run(server, "branch", "test").require("Add testing");
    run(server, "branch", "release").require("Add release");
    final String refs = sourceRefs(server);
    final GitRemote remote = new GitRemote(server.toString(), Optional.empty(), Optional.empty());
    final Client first = connect(home.resolve("sender"), remote);
    first.settings().saveBoardSettings(first.board(), BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).quickRegister(true)
        .reservedWorkers(3).singleImplementation(true).build());
    first.settings().configuration(first.board()).saveAppearance(
        new BoardAppearanceDbo(BoardTheme.FIREFLY, "", true, true));
    first.prompts().templates().save(TYPE, "Team ${categoryText}");
    first.prompts().templates().save(PromptType.COMMUNICATION, "Team communication");
    first.confirm(false);
    final Path root = first.data().resolve(CanaiDirectory.NAME);
    for (final String privateFile : List.of("prompts/secret.md", "prompts/.baselines/private.md",
        "settings.yml", "share-board-history.txt", "stage-hooks.yml", "yolo-settings.yml",
        "blog-settings.yml", "investigations/private", "ticket-templates/draft")) {
      Files.createDirectories(root.resolve(privateFile).getParent());
      Files.writeString(root.resolve(privateFile), "private");
    }
    final String initial = publish(first, remote);
    assertThat(run(server, "ls-tree", "-r", "--name-only", initial).output().lines())
        .containsExactlyInAnyOrder(".canai/board-settings.yml", ".canai/appearance.yml",
            ".canai/prompts/communication.md", ".canai/prompts/.baselines/communication.md",
            ".canai/prompts/category-check.md", ".canai/prompts/.baselines/category-check.md");
    final Client second = connect(home.resolve("receiver"), remote);
    assertThat(second.render()).endsWith("Local Design");
    assertThat(second.settings().loadBranches(second.board()).testingBranch()).isEmpty();
    assertThat(second.settings().boardOverrides(second.board()).singleImplementation()).isFalse();
    assertThat(second.settings().boardScheduling(second.board()).reservedWorkers()).isZero();
    second.confirm(true);
    assertThat(second.render()).startsWith("Team communication").endsWith("Team Design");
    assertThat(second.settings().boardOverrides(second.board()).quickRegister()).isTrue();
    assertThat(second.settings().boardOverrides(second.board()).singleImplementation()).isTrue();
    assertThat(second.settings().boardScheduling(second.board()).reservedWorkers()).isEqualTo(3);
    assertThat(second.settings().loadBranches(second.board()).testingBranch()).contains("test");
    assertThat(second.settings().configuration(second.board()).appearance().theme())
        .isEqualTo(BoardTheme.FIREFLY);
    assertThat(second.settings().configuration(second.board()).appearance().autoHideRunning())
        .isTrue();
    first.prompts().templates().reset(TYPE);
    first.prompts().templates().reset(PromptType.COMMUNICATION);
    final String reset = publish(first, remote);
    assertThat(run(server, "ls-tree", "-r", "--name-only", reset).output())
        .doesNotContain("prompts");
    assertThat(history.synchronize(second.data(), remote, initial)).contains(reset);
    history.advance(second.data(), initial, reset);
    assertThat(second.render()).endsWith("Team Design");
    second.confirm(true);
    assertThat(second.render()).endsWith("Local Design");
    assertThat(sourceRefs(server)).isEqualTo(refs);
    first.prompts().templates().save(TYPE, "Left ${categoryText}");
    second.prompts().templates().save(TYPE, "Right ${categoryText}");
    publish(first, remote);
    assertThatThrownBy(() -> publish(second, remote)).hasMessageContaining("diverged");
    assertThat(first.render()).endsWith("Left Design");
    assertThat(second.render()).endsWith("Right Design");
    Files.delete(root.resolve("prompts/.baselines/category-check.md"));
    assertThatThrownBy(() -> history.checkpoint(first.data(), remote.url()))
        .hasMessageContaining("matching prompt");
  }

  private String publish(Client client, GitRemote remote) throws IOException {
    final String head = history.checkpoint(client.data(), remote.url());
    assertThat(history.synchronize(client.data(), remote, head)).isEmpty();
    return head;
  }

  private static String sourceRefs(Path repository) {
    return run(repository, "show-ref", "main", "test", "release").require("Read source refs");
  }

  private static Client connect(Path home, GitRemote remote) throws IOException {
    // Route the fixture registration URL to the disposable repository, including the source clone.
    final GitCheckout git = mock(GitCheckout.class);
    doAnswer(call -> {
      final Path destination = call.getArgument(2);
      run(home, "clone", "--quiet", remote.url(), destination.toString()).require("Clone source");
      return null;
    }).when(git).cloneRepository(anyString(), any(), any(), any());
    doAnswer(call -> {
      new GitBoardCheckout(call.getArgument(1)).create(call.getArgument(0), remote,
          ProgressReporter.NONE);
      return null;
    }).when(git).createBoard(any(), any(), any(), any());
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final BoardBaseService boards = registrations(runtime, git);
    final BoardBaseDbo board = register(boards, "team", "source");
    final HarnessRegistry registry = new HarnessRegistry(List.of());
    final BoardSettingsManager settings =
        BoardSettingsFixture.createSettings(runtime, boards, registry);
    final PromptCatalog catalog = new PromptCatalog(List.of(new PromptDefinition(TYPE,
        ReplyKind.CATEGORY)));
    final AppPromptService app = new AppPromptService(runtime, catalog);
    app.save(TYPE, "Local ${categoryText}");
    final BoardPromptManager prompts = new BoardPromptManager(app, mock(BoardTicketManager.class),
        new BoardMemoryManager(boards), settings, catalog, new PromptContracts(), registry);
    return new Client(board, boards.boardCheckoutDirectory(board), settings,
        prompts.forBoard(board));
  }

  private record Client(BoardBaseDbo board, Path data, BoardSettingsManager settings,
                        BoardPromptService prompts) {
    void confirm(boolean incoming) throws IOException {
      settings.confirmConfiguration(board,
          settings.configuration(board).review().revision(), incoming);
    }

    String render() throws IOException {
      return prompts.render(TYPE, new PromptInput.Category("Design")).text();
    }
  }
}

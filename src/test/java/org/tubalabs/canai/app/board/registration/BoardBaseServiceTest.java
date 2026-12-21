package org.tubalabs.canai.app.board.registration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.tools.RepositoryYaml;

class BoardBaseServiceTest {
  private static final String GIT_URL = "git@example.test:team/board.git";
  @TempDir
  Path directory;
  private final YAMLMapper yaml = RepositoryYaml.builder().build();
  private final GitHubApp githubApp = mock(GitHubApp.class);

  @Test
  void savesTheBoardAndReloadsItAfterRestart() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final Path key = Files.writeString(directory.resolve("board key"), "fixture key contents");
    final GitCheckout git = mock(GitCheckout.class);
    doAnswer(call -> {
      Files.createDirectories(call.getArgument(2, Path.class).resolve(".git"));
      return null;
    }).when(git).cloneRepository(eq(GIT_URL), eq(Optional.of(key)), any(Path.class), any());
    final BoardBaseStore store = new BoardBaseStore(runtime, yaml);
    final BoardBaseService boards = new BoardBaseService(store, new BoardGitAccess(git, githubApp));

    final BoardBaseDbo connected = boards.connect("Team board", "team", GIT_URL, key.toString());

    final Path folder = runtime.path().resolve("boards/team");
    assertThat(folder.resolve("checkout/.git")).isDirectory();
    final Path settings = folder.resolve("settings.yml");
    final String saved = Files.readString(settings);
    assertThat(saved).contains("localFolder: \"boards/team/checkout\"")
        .doesNotContain("fixture key contents");
    assertThat(yaml.readValue(settings.toFile(), BoardBaseDbo.class)).isEqualTo(connected);

    Files.writeString(settings, saved.replace("boards/team/checkout", "obsolete/checkout"));
    final BoardBaseService restarted = new BoardBaseService(new BoardBaseStore(runtime, yaml),
        new BoardGitAccess(git, githubApp));
    assertThat(restarted.list()).containsExactly(connected);
    assertThat(restarted.find("team")).contains(connected);
    assertThat(restarted.checkoutFolder(connected)).isEqualTo("boards/team/checkout");
    assertThatThrownBy(() -> restarted.connect("Replacement", "team", GIT_URL, ""))
        .isInstanceOf(FileAlreadyExistsException.class);
    assertThat(restarted.find("team")).contains(connected);
  }

  @Test
  void usesACheckoutFolderSuppliedByACaller() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final BoardBaseStore store = new BoardBaseStore(runtime, yaml);
    final GitCheckout git = mock(GitCheckout.class);
    doAnswer(call -> {
      Files.createDirectories(call.getArgument(2, Path.class).resolve(".git"));
      return null;
    }).when(git).cloneRepository(eq(GIT_URL), eq(Optional.empty()), any(Path.class), any());
    final BoardBaseService boards = new BoardBaseService(store, new BoardGitAccess(git, githubApp));
    final BoardBaseDbo request = BoardBaseDbo.builder().name("Team board").id("team")
        .gitPath(GIT_URL).localFolder("boards/team/source").build();

    final BoardBaseDbo board = boards.connect(request);

    assertThat(boards.find("team")).contains(board);
    assertThat(boards.checkoutFolder(board)).isEqualTo("boards/team/source");
    assertThat(store.checkoutDirectory(board))
        .isEqualTo(runtime.path().resolve("boards/team/source"));
    assertThat(runtime.path().resolve("boards/team/source/.git")).isDirectory();
  }

  @Test
  void aFailedCloneLeavesTheFolderAvailableForRetry() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final BoardBaseStore store = new BoardBaseStore(runtime, yaml);
    final GitCheckout git = mock(GitCheckout.class);
    doAnswer(call -> {
      final Path pack = call.getArgument(2, Path.class).resolve(".git/objects/pack");
      Files.createDirectories(pack);
      final Path partial = Files.writeString(pack.resolve("tmp_pack_fixture"), "partial");
      assertThat(partial.toFile().setReadOnly()).isTrue();
      throw new GitCheckoutException("Fixture connection failed");
    }).when(git).cloneRepository(eq(GIT_URL), eq(Optional.empty()), any(Path.class), any());
    final BoardBaseService boards = new BoardBaseService(store, new BoardGitAccess(git, githubApp));

    assertThatThrownBy(() -> boards.connect("Team board", "team", GIT_URL, ""))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(boards.list()).isEmpty();
    assertThat(boards.boardsDirectory()).isEmptyDirectory();
  }

  @Test
  void rejectsTraversalAndGitRemoteHelpers() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final GitCheckout git = mock(GitCheckout.class);
    final BoardBaseService boards = new BoardBaseService(new BoardBaseStore(runtime, yaml),
        new BoardGitAccess(git, githubApp));

    assertThatThrownBy(() -> boards.connect("Team board", "../outside", GIT_URL, ""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> boards.connect("Team board", "team", "ext::example", ""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> boards.connect(
        "Team board", "team", "https://user:password@example.test/board.git", ""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> boards.connect(BoardBaseDbo.builder().name("Team board").id("team")
        .gitPath(GIT_URL).localFolder("boards/team/../outside").build()))
        .isInstanceOf(IllegalArgumentException.class);
    verifyNoInteractions(git);
  }
}

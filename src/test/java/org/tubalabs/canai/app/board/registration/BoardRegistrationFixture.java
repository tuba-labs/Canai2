package org.tubalabs.canai.app.board.registration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.tools.RepositoryYaml;

public final class BoardRegistrationFixture {
  private BoardRegistrationFixture() {
  }

  public static BoardBaseService registrations(CanaiRuntimeDirectory runtime) {
    final GitCheckout git = mock(GitCheckout.class);
    doAnswer(call -> {
      Files.createDirectory(call.getArgument(2, Path.class));
      return null;
    }).when(git).cloneRepository(anyString(), any(), any(Path.class), any());
    doAnswer(call -> {
      Files.createDirectory(call.getArgument(1, Path.class));
      return null;
    }).when(git).createBoard(any(Path.class), any(Path.class), any(), any());
    return registrations(runtime, git);
  }

  public static BoardBaseService registrations(CanaiRuntimeDirectory runtime, GitCheckout git) {
    return new BoardBaseService(new BoardBaseStore(runtime, RepositoryYaml.builder().build()),
        new BoardGitAccess(git, mock(GitHubApp.class)));
  }

  public static BoardBaseDbo register(BoardBaseService boards, String id, String checkoutName)
      throws IOException {
    return boards.connect(BoardBaseDbo.builder().id(id).name(id)
        .gitPath("https://example.test/board.git")
        .localFolder("boards/" + id + "/" + checkoutName).build());
  }
}

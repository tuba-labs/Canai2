package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMcpInstallation;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Target;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.github.GitHubAppException;

class BoardMcpInstallationTest {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team", "remote", null);
  private static final String HEAD = "a".repeat(40);
  private static final BoardBranches BRANCHES =
      new BoardBranches(Optional.of("test"), Optional.of("deploy"));
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final GitMcpInstallation git = mock(GitMcpInstallation.class);
  private final MockEnvironment environment = new MockEnvironment();
  private final BoardMcpInstallation installation = new BoardMcpInstallation(
      boards, settings, git, new BoardMcpEndpoints(environment));

  @BeforeEach
  void setUp() throws IOException {
    when(settings.branchLock(BOARD)).thenReturn(new Object());
    when(settings.loadBranches(BOARD)).thenReturn(BRANCHES);
    when(boards.checkoutDirectory(BOARD)).thenReturn(Path.of("source"));
    when(boards.remote(BOARD)).thenReturn(new GitRemote("remote", Optional.empty(),
        Optional.empty()));
  }

  @Test
  void inspectsTheSavedSourceUsingTheFixedListenerWithoutPublicationAccess() {
    environment.setProperty("server.port", "9123");
    environment.setProperty("local.server.port", "9123");
    when(git.inspect(any())).thenAnswer(call -> {
      final Target target = call.getArgument(0);
      assertThat(target.checkout()).isEqualTo(Path.of("source"));
      assertThat(target.branch()).isEqualTo("test");
      assertThat(target.edit().apply("").orElseThrow())
          .contains("http://127.0.0.1:9123/mcp/boards/team");
      return new Result(HEAD, State.MISSING, "");
    });
    assertThat(installation.inspect(BOARD).result().state()).isEqualTo(State.MISSING);
    verify(boards, never()).publicationRemote(any());
  }

  @Test
  void failedInspectionDoesNotClaimMissingOrDisclosePrivateRepositoryDetails() {
    when(git.inspect(any())).thenThrow(new GitCheckoutException("private remote"));
    final Result result = installation.inspect(BOARD).result();
    assertThat(result.state()).isEqualTo(State.ATTENTION);
    assertThat(result.message()).contains("checkout").doesNotContain("private remote");
    verify(boards, never()).publicationRemote(any());
  }

  @Test
  void neverTargetsUnsetDeploymentOrTicketBranches() throws IOException {
    for (final String name : List.of("", "DEPLOY", "canai/ticket")) {
      final Optional<String> testing = Optional.of(name).filter(value -> !value.isEmpty());
      when(settings.loadBranches(BOARD))
          .thenReturn(new BoardBranches(testing, Optional.of("deploy")));
      assertThat(installation.install(BOARD, name, "deploy", HEAD).result().state())
          .isEqualTo(State.ATTENTION);
    }
    verifyNoInteractions(git);
    verify(boards, never()).publicationRemote(any());
  }

  @Test
  void refusesTransientPortsAndUnsafeOriginOverridesWithoutEchoingThem() {
    environment.setProperty("server.port", "0");
    assertThat(installation.inspect(BOARD).result().state()).isEqualTo(State.ATTENTION);
    environment.setProperty("canai.mcp.public-origin", "https://secret@host");
    final Result unsafe = installation.inspect(BOARD).result();
    assertThat(unsafe.state()).isEqualTo(State.ATTENTION);
    assertThat(unsafe.message()).doesNotContain("secret");
    verifyNoInteractions(git);
  }

  @Test
  void checksBothBranchesAgainBeforeObtainingWriteAccess() throws IOException {
    when(settings.loadBranches(BOARD)).thenReturn(BRANCHES, BoardBranches.unset());
    requestPublication();
    final Result result = installation.install(BOARD, "test", "deploy", HEAD).result();
    assertThat(result.message()).contains("branches changed");
    verify(boards, never()).publicationRemote(any());
  }

  @Test
  void reportsDeniedAccessWithoutProviderDetails() {
    when(boards.publicationRemote(BOARD)).thenThrow(new GitHubAppException("secret"));
    requestPublication();
    final Result result = installation.install(BOARD, "test", "deploy", HEAD).result();
    assertThat(result.state()).isEqualTo(State.ATTENTION);
    assertThat(result.message()).contains("permissions").doesNotContain("secret");
  }

  private void requestPublication() {
    when(git.install(any(), any(), any())).thenAnswer(call -> {
      final Supplier<GitRemote> publication = call.getArgument(2);
      publication.get();
      throw new AssertionError("Unexpected publication access");
    });
  }
}

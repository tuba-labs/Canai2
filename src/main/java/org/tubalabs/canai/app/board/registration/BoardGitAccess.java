package org.tubalabs.canai.app.board.registration;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException.Field;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.tools.ProgressReporter;

@Component
@RequiredArgsConstructor
class BoardGitAccess {
  private final GitCheckout git;
  private final GitHubApp githubApp;

  GitRemote remote(BoardBaseDbo board) {
    return remote(board, githubApp::authorize);
  }

  GitRemote publicationRemote(BoardBaseDbo board) {
    return remote(board, githubApp::authorizePublication);
  }

  GitRemote blogRemote(GitHubRepository repository) {
    return new GitRemote(repository.cloneUrl(), Optional.empty(),
        Optional.of(githubApp.authorizePublication(repository)));
  }

  GitRemote workflowRemote(BoardBaseDbo board) {
    return remote(board, githubApp::authorizeWorkflowPublication);
  }

  private GitRemote remote(BoardBaseDbo board,
      Function<GitHubRepository, GitHubInstallationToken> authorize) {
    if (board.githubInstallationId() != null) {
      final GitHubRepository repository = GitHubRepository.fromCloneUrl(board.gitPath())
          .orElseThrow(() -> new IllegalArgumentException("Invalid GitHub board URL."));
      return new GitRemote(repository.cloneUrl(), Optional.empty(),
          Optional.of(authorize.apply(repository)));
    }
    return new GitRemote(board.gitPath(), Optional.ofNullable(board.sshKey()).map(Path::of),
        Optional.empty());
  }

  Optional<String> remoteBranchHead(BoardBaseDbo board, String branch) {
    if (board.githubInstallationId() != null) {
      final GitHubRepository repository = GitHubRepository.fromCloneUrl(board.gitPath())
          .orElseThrow(() -> new IllegalArgumentException("Invalid GitHub board URL."));
      return git.remoteBranchHead(repository, githubApp.authorize(repository), branch);
    }
    return git.remoteBranchHead(board.gitPath(), Optional.ofNullable(board.sshKey()).map(Path::of),
        branch);
  }

  void createBoard(BoardBaseDbo board, Path source, Path destination, ProgressReporter progress) {
    progress.stage("Preparing board history");
    git.createBoard(source, destination, remote(board), progress);
  }

  void verifyBoard(BoardBaseDbo board, Path directory) {
    git.verifyBoard(directory, board.gitPath());
  }

  BoardBaseDbo cloneBoard(BoardBaseDbo board, Path destination, ProgressReporter progress) {
    final Optional<Path> identity = Optional.ofNullable(board.sshKey()).map(Path::of);
    final Optional<GitHubRepository> github;
    try {
      github = identity.isEmpty()
          ? GitHubRepository.fromCloneUrl(board.gitPath()) : Optional.empty();
    } catch (final IllegalArgumentException e) {
      throw new BoardConnectionFieldException(Field.GIT_URL, e);
    }
    if (github.isEmpty()) {
      progress.stage("Cloning the source repository");
      git.cloneRepository(board.gitPath(), identity, destination, progress);
      return board;
    }
    final GitHubRepository repository = github.orElseThrow();
    progress.stage("Checking GitHub App access");
    final GitHubInstallationToken token = githubApp.authorize(repository);
    progress.stage("Cloning the source repository");
    git.cloneRepository(repository, token, destination, progress);
    return board.toBuilder().gitPath(repository.cloneUrl())
        .githubInstallationId(token.installationId()).build();
  }
}

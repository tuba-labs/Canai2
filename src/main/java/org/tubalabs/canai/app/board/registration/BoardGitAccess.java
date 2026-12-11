package org.tubalabs.canai.app.board.registration;

import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardConnectionFieldException.Field;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Component
@RequiredArgsConstructor
class BoardGitAccess {
  private final GitCheckout git;
  private final GitHubApp githubApp;

  Optional<String> remoteBranchHead(BoardBaseDbo board, String branch) {
    if (board.githubInstallationId() != null) {
      final GitHubRepository repository = GitHubRepository.fromCloneUrl(board.gitPath())
          .orElseThrow(() -> new IllegalArgumentException("Invalid GitHub board URL."));
      return git.remoteBranchHead(repository, githubApp.authorize(repository), branch);
    }
    return git.remoteBranchHead(board.gitPath(), Optional.ofNullable(board.sshKey()).map(Path::of),
        branch);
  }

  BoardBaseDbo cloneBoard(BoardBaseDbo board, Path destination) {
    final Optional<Path> identity = Optional.ofNullable(board.sshKey()).map(Path::of);
    final Optional<GitHubRepository> github;
    try {
      github = identity.isEmpty()
          ? GitHubRepository.fromCloneUrl(board.gitPath()) : Optional.empty();
    } catch (final IllegalArgumentException e) {
      throw new BoardConnectionFieldException(Field.GIT_URL, e);
    }
    if (github.isEmpty()) {
      git.cloneRepository(board.gitPath(), identity, destination);
      return board;
    }
    final GitHubRepository repository = github.orElseThrow();
    final GitHubInstallationToken token = githubApp.authorize(repository);
    git.cloneRepository(repository, token, destination);
    return board.toBuilder().gitPath(repository.cloneUrl())
        .githubInstallationId(token.installationId()).build();
  }
}

package org.tubalabs.canai.app;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.BoardConnectionFieldException.Field;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.github.GitHubApp;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class BoardBaseService {
  private final BoardBaseStore store;
  private final GitCheckout git;
  private final GitHubApp githubApp;

  public Path boardsDirectory() {
    return store.directory();
  }

  /** Returns the checkout folder relative to the Canai runtime directory. */
  public String checkoutFolder(BoardBaseDbo board) {
    return BoardFolders.checkoutPath(board);
  }

  public List<BoardBaseDbo> list() throws IOException {
    return store.list();
  }

  public Optional<BoardBaseDbo> find(String id) throws IOException {
    return store.find(id);
  }

  public Optional<String> remoteBranchHead(BoardBaseDbo board, String branch) {
    if (board.githubInstallationId() != null) {
      final GitHubRepository repository = GitHubRepository.fromCloneUrl(board.gitPath())
          .orElseThrow(() -> new IllegalArgumentException("Invalid GitHub board URL."));
      return git.remoteBranchHead(repository, githubApp.authorize(repository), branch);
    }
    return git.remoteBranchHead(board.gitPath(), Optional.ofNullable(board.sshKey()).map(Path::of),
        branch);
  }

  public BoardBaseDbo connect(String name, String folder, String gitPath, String sshKey)
      throws IOException {
    return connect(new BoardBaseDbo(folder, name, gitPath, sshKey));
  }

  public BoardBaseDbo connect(String name, String gitPath) throws IOException {
    return connect(BoardBaseDbo.builder().name(name).gitPath(gitPath).build());
  }

  public BoardBaseDbo connect(BoardBaseDbo input) throws IOException {
    final BoardBaseDbo board = BoardConnectionInput.validate(input);
    if (Files.exists(store.prepareRoot().resolve(board.id()), LinkOption.NOFOLLOW_LINKS)) {
      throw new FileAlreadyExistsException(board.id());
    }

    try (final BoardBaseStore.Staging staging = store.stage(board)) {
      final BoardBaseDbo connected = cloneBoard(board, staging.checkout());
      store.publish(staging, connected);
      return connected;
    }
  }

  private BoardBaseDbo cloneBoard(BoardBaseDbo board, Path destination) {
    final Optional<Path> identity = Optional.ofNullable(board.sshKey()).map(Path::of);
    final Optional<GitHubRepository> github;
    try {
      github = identity.isEmpty() ? GitHubRepository.fromCloneUrl(board.gitPath()) : Optional.empty();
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

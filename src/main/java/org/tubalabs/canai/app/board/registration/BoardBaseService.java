package org.tubalabs.canai.app.board.registration;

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
import org.tubalabs.canai.integration.git.GitRemote;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class BoardBaseService {
  private final BoardBaseStore store;
  private final BoardGitAccess git;

  public Path boardsDirectory() {
    return store.directory();
  }

  /** Ensures the board registry exists and returns its resolved directory. */
  public Path prepareBoardsDirectory() throws IOException {
    return store.prepareRoot();
  }

  /** Resolves the board's checkout on disk. */
  public Path checkoutDirectory(BoardBaseDbo board) throws IOException {
    return store.checkoutDirectory(board);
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
    return git.remoteBranchHead(board, branch);
  }

  public GitRemote remote(BoardBaseDbo board) {
    return git.remote(board);
  }

  public GitRemote publicationRemote(BoardBaseDbo board) {
    return git.publicationRemote(board);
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
      final BoardBaseDbo connected = git.cloneBoard(board, staging.checkout());
      store.publish(staging, connected);
      return connected;
    }
  }

}

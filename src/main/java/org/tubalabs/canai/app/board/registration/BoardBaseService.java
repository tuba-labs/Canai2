package org.tubalabs.canai.app.board.registration;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.board.configuration.ConfigurationFiles;
import org.tubalabs.canai.board.configuration.ConfigurationReceiptDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.tools.ProgressReporter;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class BoardBaseService implements BoardLookup {
  private final BoardBaseStore store;
  private final BoardGitAccess git;
  private final Map<Path, String> checked = new HashMap<>();

  @EventListener(OwnershipAcquired.class)
  synchronized void discardChecks() {
    checked.clear();
  }

  public Path boardsDirectory() {
    return store.directory();
  }

  /** Ensures the board registry exists and returns its resolved directory. */
  public Path prepareBoardsDirectory() throws IOException {
    return store.prepareRoot();
  }

  /** Compatibility accessor for callers operating on source code. */
  public Path checkoutDirectory(BoardBaseDbo board) throws IOException {
    return sourceCheckoutDirectory(board);
  }

  public Path sourceCheckoutDirectory(BoardBaseDbo board) throws IOException {
    return store.checkoutDirectory(board);
  }

  /** Provision older registrations once, keeping a missing registered checkout recoverable. */
  public synchronized Path boardCheckoutDirectory(BoardBaseDbo board) throws IOException {
    final Path source = sourceCheckoutDirectory(board);
    final Path data = store.boardCheckoutDirectory(board);
    final Path marker = data.resolveSibling(".board-initialized");
    try {
      if (!Files.exists(data, LinkOption.NOFOLLOW_LINKS)) {
        if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
          throw new IOException("Restore the missing board checkout at " + data);
        }
        git.createBoard(board, source, data, ProgressReporter.NONE);
      }
      if (!board.gitPath().equals(checked.get(data))) {
        git.verifyBoard(board, data);
        checked.put(data, board.gitPath());
      }
    } catch (final GitCheckoutException e) {
      throw new IOException(
          "Cannot open board data for " + board.name() + ". " + e.getMessage(), e);
    }
    if (!Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
      Files.createFile(marker);
    }
    return data;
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

  public GitRemote blogRemote(GitHubRepository repository) {
    return git.blogRemote(repository);
  }

  public GitRemote workflowRemote(BoardBaseDbo board) {
    return git.workflowRemote(board);
  }

  public BoardBaseDbo connect(String name, String folder, String gitPath, String sshKey)
      throws IOException {
    return connect(new BoardBaseDbo(folder, name, gitPath, sshKey));
  }

  public BoardBaseDbo connect(String name, String gitPath) throws IOException {
    return connect(name, gitPath, ProgressReporter.NONE);
  }

  public BoardBaseDbo connect(String name, String gitPath, ProgressReporter progress)
      throws IOException {
    return connect(BoardBaseDbo.builder().name(name).gitPath(gitPath).build(), progress);
  }

  public BoardBaseDbo connect(BoardBaseDbo input) throws IOException {
    return connect(input, ProgressReporter.NONE);
  }

  private BoardBaseDbo connect(BoardBaseDbo input, ProgressReporter progress) throws IOException {
    progress.stage("Checking board details");
    final BoardBaseDbo board = BoardConnectionInput.validate(input);
    if (Files.exists(store.prepareRoot().resolve(board.id()), LinkOption.NOFOLLOW_LINKS)) {
      throw new FileAlreadyExistsException(board.id());
    }

    try (final BoardBaseStore.Staging staging = store.stage(board)) {
      final BoardBaseDbo connected = git.cloneBoard(board, staging.checkout(), progress);
      final Path data = staging.directory().resolve(BoardFolders.boardName(connected));
      git.createBoard(connected, staging.checkout(), data, progress);
      progress.stage("Saving the board");
      if (Files.isDirectory(data, LinkOption.NOFOLLOW_LINKS)) {
        Files.createFile(staging.directory().resolve(".board-initialized"));
      }
      // Neither a fresh source clone nor the data branch is a trusted legacy installation.
      new ConfigurationFiles(data).remember(ConfigurationReceiptDbo.empty());
      store.publish(staging, connected);
      return connected;
    }
  }

}

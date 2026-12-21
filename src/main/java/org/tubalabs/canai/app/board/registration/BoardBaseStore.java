package org.tubalabs.canai.app.board.registration;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.git.TemporaryGitDirectory;

@Component
final class BoardBaseStore {
  private static final String SETTINGS = "settings.yml";
  private static final String STAGING_PREFIX = ".connecting-";
  private final Path directory;
  private final YAMLMapper yaml;

  BoardBaseStore(CanaiRuntimeDirectory runtimeDirectory, @Qualifier("yamlMapper") YAMLMapper yaml) {
    directory = runtimeDirectory.path().resolve(BoardFolders.ROOT);
    this.yaml = yaml;
  }

  Path directory() {
    return directory;
  }

  Path prepareRoot() throws IOException {
    return Files.createDirectories(directory).toRealPath();
  }

  Path checkoutDirectory(BoardBaseDbo board) throws IOException {
    if (!BoardFolders.validName(board.id())) {
      throw new IllegalArgumentException("Invalid board ID.");
    }
    final Path registration = prepareRoot().resolve(board.id());
    final Path source = registration.resolve(BoardFolders.checkoutName(board));
    if (Files.isSymbolicLink(registration) || Files.isSymbolicLink(source)) {
      throw new IOException("Cannot use a linked board checkout.");
    }
    return source;
  }

  Path boardCheckoutDirectory(BoardBaseDbo board) throws IOException {
    final Path path = checkoutDirectory(board).resolveSibling(BoardFolders.boardName(board));
    if (Files.isSymbolicLink(path)) {
      throw new IOException("Cannot use a linked board data directory.");
    }
    return path;
  }

  Staging stage(BoardBaseDbo board) throws IOException {
    final Path root = prepareRoot();
    return new Staging(root, new TemporaryGitDirectory(root, STAGING_PREFIX),
        BoardFolders.checkoutName(board));
  }

  void publish(Staging staging, BoardBaseDbo board) throws IOException {
    final Path root = directory.toRealPath();
    final Path source = staging.checkedDirectory();
    final Path destination = root.resolve(board.id()).normalize();
    if (!root.equals(source.getParent()) || !root.equals(destination.getParent())
        || !BoardFolders.validName(board.id())) {
      throw new IOException("Cannot publish a registration outside the boards directory.");
    }
    final byte[] settings = yaml.writeValueAsBytes(board);
    Files.write(source.resolve(SETTINGS), settings, StandardOpenOption.CREATE_NEW);
    Files.move(source, destination);
  }

  List<BoardBaseDbo> list() throws IOException {
    final Path root = prepareRoot();
    final List<BoardBaseDbo> boards = new ArrayList<>();
    try (final DirectoryStream<Path> entries = Files.newDirectoryStream(root)) {
      for (final Path entry : entries) {
        find(root, entry.getFileName().toString()).ifPresent(boards::add);
      }
    }
    return boards.stream()
        .sorted(Comparator.comparing(BoardBaseDbo::name).thenComparing(BoardBaseDbo::id))
        .toList();
  }

  Optional<BoardBaseDbo> find(String id) throws IOException {
    return find(prepareRoot(), id);
  }

  private Optional<BoardBaseDbo> find(Path root, String id) throws IOException {
    if (!BoardFolders.validName(id)) {
      return Optional.empty();
    }
    final Path directory = root.resolve(id);
    final Path settings = directory.resolve(SETTINGS);
    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
        || !Files.isRegularFile(settings, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.empty();
    }
    final BoardBaseDbo board = yaml.readValue(Files.readAllBytes(settings), BoardBaseDbo.class);
    if (board == null || !id.equals(board.id())
        || board.name() == null || board.gitPath() == null) {
      throw new IOException("Invalid board registration in " + settings);
    }
    final String checkout = BoardFolders.checkoutPath(board);
    return Optional.of(checkout.equals(board.localFolder()) ? board
        : board.toBuilder().localFolder(checkout).build());
  }

  record Staging(Path root, TemporaryGitDirectory temp, String checkoutName)
      implements AutoCloseable {
    Path directory() {
      return temp.path();
    }

    Path checkout() {
      return directory().resolve(checkoutName);
    }

    @Override
    public void close() throws IOException {
      checkedDirectory();
      temp.close();
    }

    private Path checkedDirectory() throws IOException {
      final Path target = directory().toAbsolutePath().normalize();
      if (!root.equals(target.getParent())
          || !target.getFileName().toString().startsWith(STAGING_PREFIX)) {
        throw new IOException("Cannot clean up a directory outside board connection staging.");
      }
      return target;
    }
  }
}

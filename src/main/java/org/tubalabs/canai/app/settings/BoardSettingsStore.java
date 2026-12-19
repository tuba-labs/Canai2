package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
@RequiredArgsConstructor
@Slf4j
class BoardSettingsStore {
  private static final String SETTINGS = "board-settings.yml";

  private final CanaiRuntimeDirectory runtimeDirectory;
  private final BoardBaseService boards;
  private final YamlSettingsStore yaml;

  Optional<BoardSettingsDbo> loadApp() throws IOException {
    return yaml.load(runtimeDirectory.path().resolve(SETTINGS), BoardSettingsDbo.class);
  }

  void saveApp(BoardSettingsDbo settings) throws IOException {
    yaml.save(runtimeDirectory.path().resolve(SETTINGS), settings);
  }

  Optional<BoardSettingsDbo> loadBoard(BoardBaseDbo board) throws IOException {
    final Optional<BoardSettingsDbo> saved = yaml.load(boardSettingsFile(board),
        BoardSettingsDbo.class);
    if (saved.isEmpty()) {
      return saved;
    }
    // A checkout, including a cloned settings file, cannot opt a project into publication.
    final Optional<BlogSettingsDbo> blog = blog(board);
    return saved.map(value -> value.toBuilder()
        .publishBlog(blog.map(BlogSettingsDbo::publish).orElse(false))
        .includeBlogDetails(blog.map(BlogSettingsDbo::details).orElse(false)).build());
  }

  private Optional<BlogSettingsDbo> blog(BoardBaseDbo board) {
    try {
      return yaml.load(blogFile(board), BlogSettingsDbo.class)
          .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()));
    } catch (final IOException e) {
      log.warn("Blog disabled for {} because local settings could not be read", board.id(), e);
      return Optional.empty();
    }
  }

  void saveBoard(BoardBaseDbo board, BoardSettingsDbo settings) throws IOException {
    if (settings.publishBlog() && (board.gitPath() == null
        || GitHubRepository.fromCloneUrl(board.gitPath()).isEmpty())) {
      throw new IllegalArgumentException("Publishing requires a registered GitHub repository.");
    }
    yaml.save(boardSettingsFile(board), settings.toBuilder()
        .publishBlog(false).includeBlogDetails(false).build());
    final Path local = blogFile(board);
    if (settings.publishBlog() || settings.includeBlogDetails()
        || Files.exists(local, LinkOption.NOFOLLOW_LINKS)) {
      yaml.save(local, new BlogSettingsDbo(board.gitPath(), settings.publishBlog(),
          settings.includeBlogDetails()));
    }
  }

  private Path blogFile(BoardBaseDbo board) throws IOException {
    return boards.checkoutDirectory(board).resolveSibling("blog-settings.yml");
  }

  private Path boardSettingsFile(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.checkoutDirectory(board);
    final Path settingsDirectory = checkout.resolve(CanaiDirectory.NAME);
    if (!Files.isDirectory(checkout, LinkOption.NOFOLLOW_LINKS)
        || Files.isSymbolicLink(checkout.getParent())
        || Files.isSymbolicLink(settingsDirectory)) {
      throw new IOException("Board settings require a local checkout at " + checkout);
    }
    return settingsDirectory.resolve(SETTINGS);
  }
}

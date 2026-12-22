package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
@Slf4j
class BlogSettingsStore {
  private final BoardBaseService boards;
  private final YamlSettingsStore yaml;

  Optional<BlogSettingsDbo> available(BoardBaseDbo board) {
    try {
      return read(board);
    } catch (final IOException e) {
      log.warn("Blog disabled for {} because local settings could not be read", board.id(), e);
      return Optional.empty();
    }
  }

  Optional<BlogSettingsDbo> read(BoardBaseDbo board) throws IOException {
    return yaml.load(file(board), BlogSettingsDbo.class)
        .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()));
  }

  // Serialize the ownership check and atomic settings replacement across all registrations.
  synchronized void save(BoardBaseDbo board, BlogSettingsDbo settings) throws IOException {
    final Optional<String> previous = read(board).flatMap(BlogSettingsDbo::separateRepository);
    final boolean switching = !previous.equals(settings.separateRepository());
    if (switching || settings.publish()) {
      final GitHubRepository target = GitHubRepository.fromCloneUrl(settings.destination())
          .orElseThrow(() -> new IllegalArgumentException("Enter an existing GitHub repository."));
      if (switching && hasSite(board, target)) {
        throw new IllegalArgumentException("This site was retired. Choose a fresh repository "
            + "to keep the old site unchanged.");
      }
      for (final BoardBaseDbo other : boards.list()) {
        if (board.id().equals(other.id())) {
          continue;
        }
        final String selected = read(other).map(BlogSettingsDbo::destination)
            .orElse(other.gitPath());
        if (GitHubRepository.fromCloneUrl(selected).filter(repo ->
            repo.cloneUrl().equalsIgnoreCase(target.cloneUrl())).isPresent()
            || hasSite(other, target)) {
          throw new IllegalArgumentException("That publishing repository belongs to board "
              + other.name() + ". Choose a different repository.");
        }
      }
    }
    yaml.save(file(board), settings);
  }

  private boolean hasSite(BoardBaseDbo board, GitHubRepository target) throws IOException {
    final Path checkout = boards.sourceCheckoutDirectory(board);
    final Path root = BlogLocation.directory(checkout, board);
    final boolean source = GitHubRepository.fromCloneUrl(board.gitPath())
        .filter(repo -> repo.cloneUrl().equalsIgnoreCase(target.cloneUrl())).isPresent();
    final Path destination = BlogLocation.destination(root,
        source ? Optional.empty() : Optional.of(target.cloneUrl()));
    return new RepositoryFiles(checkout.getParent()).directory(destination.resolve("site"));
  }

  private Path file(BoardBaseDbo board) throws IOException {
    return boards.checkoutDirectory(board).resolveSibling("blog-settings.yml");
  }
}

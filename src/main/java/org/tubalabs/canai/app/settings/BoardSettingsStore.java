package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
@RequiredArgsConstructor
class BoardSettingsStore {
  private static final String SETTINGS = "board-settings.yml";

  private final CanaiRuntimeDirectory runtimeDirectory;
  private final BoardBaseService boards;
  private final YamlSettingsStore yaml;
  private final BlogSettingsStore blogs;

  Optional<BoardSettingsDbo> loadApp() throws IOException {
    return yaml.load(runtimeDirectory.path().resolve(SETTINGS), BoardSettingsDbo.class);
  }

  void saveApp(BoardSettingsDbo settings) throws IOException {
    yaml.save(runtimeDirectory.path().resolve(SETTINGS), settings);
  }

  Optional<BoardSettingsDbo> loadBoard(BoardBaseDbo board) throws IOException {
    final Optional<BoardSettingsDbo> saved = yaml.load(boardSettingsFile(board),
        BoardSettingsDbo.class);
    // A checkout, including a cloned settings file, cannot opt a project into publication.
    final Optional<BlogSettingsDbo> blog = blogs.available(board);
    if (saved.isEmpty() && blog.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(saved.orElseGet(() -> BoardSettingsDbo.builder().build()).toBuilder()
        .publishBlog(blog.map(BlogSettingsDbo::publish).orElse(false))
        .includeBlogDetails(blog.map(BlogSettingsDbo::details).orElse(false)).build());
  }

  void saveBoard(BoardBaseDbo board, BoardSettingsDbo settings) throws IOException {
    yaml.save(boardSettingsFile(board), settings.toBuilder()
        .publishBlog(false).includeBlogDetails(false).build());
  }

  ContextSettingsDbo context(BoardBaseDbo board) throws IOException {
    return yaml.load(contextFile(board), ContextSettingsDbo.class)
        .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()))
        .orElseGet(() -> ContextSettingsDbo.defaults(board.gitPath()));
  }

  void context(BoardBaseDbo board, ContextSettingsDbo value) throws IOException {
    yaml.save(contextFile(board), value);
  }

  private Path contextFile(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("repository-context.yml");
  }

  CodebaseSettingsDbo codebase(BoardBaseDbo board) throws IOException {
    return yaml.load(codebaseFile(board), CodebaseSettingsDbo.class)
        .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()))
        .orElseGet(() -> new CodebaseSettingsDbo(board.gitPath(), false));
  }

  void codebase(BoardBaseDbo board, boolean enabled) throws IOException {
    yaml.save(codebaseFile(board), new CodebaseSettingsDbo(board.gitPath(), enabled));
  }

  private Path codebaseFile(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("codebase-memory.yml");
  }

  YoloSettingsDbo yolo(BoardBaseDbo board) throws IOException {
    return yaml.load(yoloFile(board), YoloSettingsDbo.class)
        .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()))
        .orElseGet(() -> new YoloSettingsDbo(board.gitPath(), false, true));
  }

  void saveYolo(BoardBaseDbo board, YoloSettingsDbo value) throws IOException {
    yaml.save(yoloFile(board), value);
  }

  HealthSettingsDbo health(BoardBaseDbo board) throws IOException {
    return yaml.load(healthFile(board), HealthSettingsDbo.class)
        .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()))
        .orElseGet(() -> new HealthSettingsDbo(board.gitPath(), false, "02:00", "05:00",
            12, EnumSet.allOf(HealthCheck.class)));
  }

  void saveHealth(BoardBaseDbo board, HealthSettingsDbo value) throws IOException {
    yaml.save(healthFile(board), value);
  }

  private Path healthFile(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("code-health.yml");
  }

  DreamSettingsDbo dreaming(BoardBaseDbo board) throws IOException {
    return yaml.load(dreamFile(board), DreamSettingsDbo.class)
        .filter(value -> board.gitPath() != null && board.gitPath().equals(value.repository()))
        .orElseGet(() -> new DreamSettingsDbo(board.gitPath(), false, "02:00", "05:00", false));
  }

  void saveDreaming(BoardBaseDbo board, DreamSettingsDbo value) throws IOException {
    yaml.save(dreamFile(board), value);
  }

  private Path dreamFile(BoardBaseDbo board) throws IOException {
    return boards.sourceCheckoutDirectory(board).resolveSibling("dream-settings.yml");
  }

  private Path yoloFile(BoardBaseDbo board) throws IOException {
    return boards.checkoutDirectory(board).resolveSibling("yolo-settings.yml");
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

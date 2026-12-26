package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tomlj.Toml;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust;
import org.tubalabs.canai.tools.RepositoryFiles;

class WorkspacePoolTest {
  @TempDir
  Path home;
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
  private Path source;
  private Path config;
  private WorkspacePool pool;
  private BoardProjectTrust trust;

  @BeforeEach
  void setup() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final BoardBaseService boards = mock(BoardBaseService.class);
    source = Files.createDirectories(runtime.path().resolve("checkout"));
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    config = home.resolve("config.toml");
    trust = new BoardProjectTrust(runtime, boards, new CodexTrust(home.toString(), ""));
    pool = new WorkspacePool(runtime.runs().resolve(board.id()), source, board.gitPath(), 3, trust);
  }

  @Test
  void grantsOnlyThisRegistrationsIdleCheckoutsAndTracksMoves() throws IOException {
    final Path first = park("a".repeat(40));
    final Path second = park("b".repeat(64));
    final String name = first.getFileName().toString();
    final Path other = new WorkspacePool(pool.runs().resolveSibling("other"), source,
        board.gitPath(), 1, trust).directory();
    final Path previous = new WorkspacePool(pool.runs(), source, "old", 1, trust).directory();
    for (final Path root : List.of(other, previous, pool.directory().resolve(".canai-retired-1"))) {
      Files.createDirectories(root.resolve(name).resolve(".git"));
    }
    Files.createDirectories(pool.directory().resolve("staging/.git"));
    assertThat(trust.change(board, true)).isTrue();
    assertThat(projects()).containsExactlyInAnyOrder(source, first, second);
    final Path third = park("c".repeat(40));
    assertThat(projects()).containsExactlyInAnyOrder(source, first, second, third);
    final Path stage = pool.runs().resolve("stage");
    assertThat(pool.claim(stage)).contains("a".repeat(40));
    assertThat(projects()).containsExactlyInAnyOrder(source, second, third);
    new WorkspacePool(pool.runs(), source, board.gitPath(), 1, trust).trim();
    assertThat(projects()).containsExactlyInAnyOrder(source, second);
    assertThat(trust.change(board, false)).isTrue();
    assertThat(second).isDirectory();
    assertThat(Files.readString(config)).isEmpty();
  }

  @Test
  void independentAndRevokedTrustLeaveParkingAndClaimingUnmanaged() throws IOException {
    final String user = "[projects.'" + source + "']\ntrust_level = 'trusted' # personal\n";
    Files.writeString(config, user);
    for (final String name : List.of("independent", "revoked")) {
      if (name.equals("revoked")) {
        assertThat(trust.change(board, true)).isTrue();
        assertThat(trust.change(board, false)).isTrue();
      }
      park("a".repeat(40));
      assertThat(Files.readString(config)).isEqualTo(user);
      final Path workspace = Files.createDirectory(pool.runs().resolve(name)).resolve("workspace");
      assertThat(pool.claim(workspace)).isPresent();
      trust.inherit(source, workspace);
      assertThat(Files.readString(config)).isEqualTo(user);
    }
  }

  private Path park(String commit) throws IOException {
    final Path stage = pool.runs().resolve("staging");
    Files.createDirectories(stage.resolve(".git"));
    pool.park(stage, commit);
    return new RepositoryFiles(pool.runs()).entries(pool.directory()).stream()
        .filter(path -> path.getFileName().toString().startsWith(commit)).findFirst().orElseThrow();
  }

  private Set<Path> projects() throws IOException {
    return Toml.parse(Files.readString(config)).getTable("projects").keySet().stream()
        .map(Path::of).collect(Collectors.toSet());
  }
}

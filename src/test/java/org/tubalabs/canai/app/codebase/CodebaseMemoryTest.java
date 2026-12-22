package org.tubalabs.canai.app.codebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.integration.git.TestingSnapshot;

class CodebaseMemoryTest {
  @Test
  void invalidatesStaleAndUnavailableResults(@TempDir Path home) throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final CodebaseExecutable executable = mock(CodebaseExecutable.class);
    final TestingSnapshot git = mock(TestingSnapshot.class);
    final CodebaseCli cli = mock(CodebaseCli.class);
    final CodebaseMemory memory = new CodebaseMemory(boards, settings, executable, git,
        new CodebaseRuntime(cli, new LensSession()));
    final BoardBaseDbo board = new BoardBaseDbo("one", "One", "example", null);
    final Path source = home.resolve("checkout");
    final CodebaseProject project = new CodebaseProject(home.resolve("index"), home.resolve("cbm"));
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(settings.codebaseEnabled(board)).thenReturn(true);
    when(settings.loadBranches(board)).thenReturn(branch("test"));
    when(executable.find()).thenReturn(Optional.empty());
    memory.refresh(board);
    assertThat(memory.status(board).message()).contains("installation");
    when(executable.find()).thenReturn(Optional.of(project.executable()));
    when(executable.project(source)).thenReturn(project);
    when(git.fetch(source, null, "test")).thenReturn("one", "one", "two");
    when(git.tracked(source, "test")).thenReturn("one");
    doAnswer(call -> {
      Files.createDirectories(project.cache());
      Files.writeString(project.cache().resolve("canai.db"), "graph");
      return null;
    }).when(cli).index(project);
    memory.refresh(board);
    memory.refresh(board);
    verify(cli).index(project);
    assertThat(memory.status(board).revision()).contains("one");
    final GraphQuery query = new GraphQuery("callers", "start");
    when(cli.query(project, query)).thenReturn(JsonNodeFactory.instance.arrayNode().add("caller"));
    assertThat(memory.query(board, query).toString()).contains("one", "caller");
    assertThatThrownBy(() -> memory.query(board.toBuilder().id("two").build(), query))
        .isInstanceOf(IOException.class);
    when(git.tracked(source, "test")).thenReturn("two");
    assertThat(memory.status(board).ready()).isFalse();
    memory.refresh(board);
    assertThat(memory.status(board).revision()).contains("two");
    when(settings.loadBranches(board)).thenReturn(branch("next"));
    when(git.fetch(source, null, "next")).thenReturn("three")
        .thenThrow(new IllegalStateException());
    when(git.tracked(source, "next")).thenReturn("three");
    assertThatThrownBy(() -> memory.query(board, query)).isInstanceOf(IOException.class);
    memory.refresh(board);
    assertThat(memory.status(board).revision()).contains("three");
    memory.refresh(board);
    assertThat(memory.status(board).message()).contains("Refresh failed");
    when(settings.codebaseEnabled(board)).thenReturn(false);
    memory.refresh(board);
    verify(cli, times(3)).index(any());
    assertThatThrownBy(() -> memory.query(board, query)).isInstanceOf(IOException.class);
    assertThatThrownBy(() -> memory.explore(board, "/", new byte[0]))
        .isInstanceOf(IOException.class);
  }

  private BoardBranches branch(String name) {
    return new BoardBranches(Optional.of(name), Optional.empty());
  }
}

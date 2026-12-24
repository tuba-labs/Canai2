package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.codebase.CodebaseMemory;
import org.tubalabs.canai.app.codebase.GraphQuery;

class CodebaseToolsTest {
  @Test
  void restrictsManagedAndDirectReadsToTheAuthenticatedBoard() throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final CodebaseMemory memory = mock(CodebaseMemory.class);
    final CodebaseTools tools = new CodebaseTools(memory);
    final GraphQuery query = new GraphQuery("callers", "open");
    when(memory.query(board, query)).thenReturn(JsonNodeFactory.instance.objectNode()
        .put("revision", "abc").put("caller", "start"));
    assertThat(tools.call(board, Map.of("mode", "callers", "symbol", "open"))
        .content().toString())
        .contains("abc", "start");
    assertThat(tools.call(board, Map.of("mode", "status", "board", "elsewhere")).isError())
        .isTrue();
    assertThat(tools.call(board, Map.of("mode", "delete_project")).isError()).isTrue();
    assertThat(tools.call(board, Map.of("mode", "callers", "symbol", "' OR 1")).isError())
        .isTrue();
    org.mockito.Mockito.verify(memory).query(board, query);
    verifyNoMoreInteractions(memory);
    assertThat(new BoardTools(List.of(tools), null).tools(board)).extracting(BoardTool::definition)
        .contains(CodebaseTools.DEFINITION);
  }
}

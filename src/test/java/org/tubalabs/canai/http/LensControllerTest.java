package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.codebase.CodebaseMemory;

class LensControllerTest {
  @Test
  void permitsOnlyBoardScopedReads() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    final CodebaseMemory memory = mock(CodebaseMemory.class);
    final BoardBaseDbo board = new BoardBaseDbo("sample", "Sample", "fixture", null);
    final LensController lens = new LensController(boards, memory);
    final ObjectMapper json = new ObjectMapper();
    final String rpc = """
        {"method":"tools/call","id":1,"params":{"name":"%s","arguments":{"project":"%s"}}}
        """;
    final LinkedMultiValueMap<String, String> args = new LinkedMultiValueMap<>();
    args.add("project", "other");
    assertThatThrownBy(() -> lens.api("sample", "tree", args))
        .isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> lens.api("sample", "browse", new LinkedMultiValueMap<>()))
        .isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> lens.rpc("sample", json.readTree(rpc.formatted("query_graph", "x"))))
        .isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> lens.rpc("sample",
        json.readTree(rpc.formatted("delete_project", "canai"))))
        .isInstanceOf(ResponseStatusException.class);
    verifyNoInteractions(memory);
    when(boards.find("sample")).thenReturn(Optional.of(board));
    final byte[] tree = json.writeValueAsBytes("root");
    when(memory.explore(eq(board), eq("/api/tree?project=canai"), any())).thenReturn(tree);
    assertThat(lens.api("sample", "tree", new LinkedMultiValueMap<>())).isEqualTo(tree);
    when(memory.explore(eq(board), eq("/rpc"), any())).thenReturn(tree);
    assertThat(lens.rpc("sample", json.readTree(rpc.formatted("query_graph", "canai"))))
        .isEqualTo(tree);
  }
}

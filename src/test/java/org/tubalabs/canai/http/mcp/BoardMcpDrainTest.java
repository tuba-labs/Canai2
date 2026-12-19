package org.tubalabs.canai.http.mcp;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;
import org.tubalabs.canai.integration.ai.McpConnection;

@SpringBootTest(properties = "canai.engine.enabled=false")
@AutoConfigureMockMvc
class BoardMcpDrainTest {
  private static final String PATH = "/mcp/boards/team-1";

  @TempDir
  static Path runtime;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  void servesAuthenticatedMcpThroughShutdownButRejectsWrites(@Autowired MockMvc mvc,
      @Autowired WorkDrain drain, @Autowired BoardMcpAccess access,
      @Autowired BoardBaseService boards) throws Exception {
    final Path registration = Files.createDirectories(runtime.resolve("boards/team-1"));
    Files.writeString(registration.resolve("settings.yml"), """
        id: team-1
        name: Team
        gitPath: fixture
        """);
    final BoardBaseDbo board = boards.find("team-1").orElseThrow();
    final WebServerInitializedEvent started = mock(WebServerInitializedEvent.class);
    final WebServer listener = mock(WebServer.class);
    when(started.getWebServer()).thenReturn(listener);
    when(listener.getPort()).thenReturn(8081);
    access.listening(started);
    drain.drain();

    try (final McpConnection connection = access.connect(board, Optional.empty()).orElseThrow()) {
      final String header = "Bearer " + connection.token();
      mvc.perform(request("initialize", """
          {"protocolVersion":"2025-06-18","capabilities":{},
           "clientInfo":{"name":"fixture","version":"1"}}
          """).header("Authorization", header)).andExpect(status().isOk())
          .andExpect(jsonPath("$.result.serverInfo").exists());
      mvc.perform(request("tools/list", "{}").header("Authorization", header))
          .andExpect(status().isOk()).andExpect(jsonPath("$.result.tools").isArray());
    }
    mvc.perform(request("tools/list", "{}")).andExpect(status().isUnauthorized());
    mvc.perform(post("/r/team-1/tickets")).andExpect(status().isServiceUnavailable());
    mvc.perform(post(PATH + "/edit")).andExpect(status().isServiceUnavailable());
    mvc.perform(put(PATH)).andExpect(status().isServiceUnavailable());
  }

  private static MockHttpServletRequestBuilder request(String method, String params) {
    return post(PATH).header("Host", "127.0.0.1:8081").with(request -> {
      request.setLocalPort(8081);
      return request;
    }).accept("application/json", "text/event-stream").contentType("application/json")
        .content("""
            {"jsonrpc":"2.0","id":1,"method":"%s","params":%s}
            """.formatted(method, params));
  }
}

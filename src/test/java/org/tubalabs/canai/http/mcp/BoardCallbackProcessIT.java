package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ListToolsResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.management.ObjectName;
import javax.management.StandardMBean;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.LocalJmx;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.McpConnection;

@Tag("manual-integration")
@Timeout(60)
class BoardCallbackProcessIT {
  @Test
  void sameMcpEndpointSurvivesBrokenConnectorAndBoardExit(@TempDir Path temp) throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "fixture", null);
    final BoardMcpAccess access = new BoardMcpAccess(id -> Optional.of(board),
        ResourceLeaseManager.service(), new RestartAdmission());
    try (final Child first = Child.start(temp.resolve("first"));
         final AgentBoardRoute route = new AgentBoardRoute();
         final AgentMcpListener listener = new AgentMcpListener(access, route,
             new CanaiRuntimeDirectory("", temp.toString()));
         final McpConnection connection = access.connect(board, Optional.of("pinned")).orElseThrow();
         final HttpClient client = HttpClient.newHttpClient()) {
      final AtomicReference<LocalJmx<AgentBoardMBean>> attached = new AtomicReference<>();
      route.bind(new BoardCallbackLink(() -> {
        final LocalJmx<AgentBoardMBean> link = LocalJmx.open(first.process().pid(),
            AgentBoardMBean.NAME, AgentBoardMBean.class);
        attached.set(link);
        return link;
      }));
      final HttpRequest discover = request(connection, """
          {"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}
          """);
      assertTools(client.send(discover, HttpResponse.BodyHandlers.ofString()), "first");
      assertThat(route.interact("opaque request")).isEqualTo("first opaque request");
      final HttpRequest read = request(connection, """
          {"jsonrpc":"2.0","id":1,"method":"tools/call",
           "params":{"name":"list_categories","arguments":{}}}
          """);
      assertReply(client.send(read, HttpResponse.BodyHandlers.ofString()), "first");
      final LocalJmx<AgentBoardMBean> broken = attached.get();
      broken.close();
      assertReply(client.send(read, HttpResponse.BodyHandlers.ofString()), "first");
      assertThat(attached.get()).isNotSameAs(broken);

      Files.createFile(first.directory().resolve("hold"));
      final CompletableFuture<HttpResponse<String>> pending =
          client.sendAsync(read, HttpResponse.BodyHandlers.ofString());
      await().atMost(Duration.ofSeconds(5)).until(() ->
          Files.exists(first.directory().resolve("reading")));
      first.stop();
      final CompletableFuture<HttpResponse<String>> listing =
          client.sendAsync(discover, HttpResponse.BodyHandlers.ofString());
      try (final Child replacement = Child.start(temp.resolve("next"))) {
        assertThat(pending).isNotDone();
        assertThat(listing).isNotDone();
        route.bind(replacement.process().pid());
        assertThat(route.interact("opaque request")).isEqualTo("next opaque request");
        assertTools(listing.get(5, TimeUnit.SECONDS), "next");
        assertReply(pending.get(5, TimeUnit.SECONDS), "next");
      }
    }
  }

  private static HttpRequest request(McpConnection connection, String body) {
    return HttpRequest.newBuilder(connection.endpoint())
        .header("Authorization", "Bearer " + connection.token())
        .header("Accept", "application/json, text/event-stream")
        .header("Content-Type", "application/json")
        .timeout(Duration.ofSeconds(20)).POST(HttpRequest.BodyPublishers.ofString(body)).build();
  }

  private static void assertTools(HttpResponse<String> response, String owner) throws IOException {
    assertThat(response.statusCode()).isEqualTo(200);
    final ObjectMapper json = new ObjectMapper();
    assertThat(json.readTree(response.body()).at("/result/tools/0/description").asText())
        .isEqualTo(owner);
  }

  private static void assertReply(HttpResponse<String> result, String owner) throws IOException {
    assertThat(result.statusCode()).isEqualTo(200);
    assertThat(new ObjectMapper().readTree(result.body()).at("/result/content/0/text").asText())
        .isEqualTo(owner + " pinned");
  }

  private record Child(Process process, Path directory) implements AutoCloseable {
    static Child start(Path directory) throws IOException {
      Files.createDirectories(directory);
      final String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
      final Process process = new ProcessBuilder(java, "-Djava.rmi.server.hostname=127.0.0.1",
          "-cp", System.getProperty("java.class.path"), Fixture.class.getName(),
          directory.toString()).redirectErrorStream(true)
          .redirectOutput(directory.resolve("fixture.log").toFile()).start();
      try {
        await().atMost(Duration.ofSeconds(10)).until(() -> Files.exists(directory.resolve("ready")));
        return new Child(process, directory);
      } catch (final RuntimeException | Error failure) {
        process.destroyForcibly();
        throw failure;
      }
    }

    void stop() throws InterruptedException {
      process.destroyForcibly();
      assertThat(process.waitFor(5, TimeUnit.SECONDS)).isTrue();
    }

    @Override
    public void close() throws InterruptedException {
      if (process.isAlive()) {
        stop();
      }
    }
  }

  /** Standalone callback fixture. No board engine, Git access or Codex invocation. */
  public record Fixture(Path directory) implements AgentBoardMBean {
    public static void main(String[] args) throws Exception {
      final Path directory = Path.of(args[0]);
      ManagementFactory.getPlatformMBeanServer().registerMBean(
          new StandardMBean(new Fixture(directory), AgentBoardMBean.class), new ObjectName(NAME));
      Files.createFile(directory.resolve("ready"));
      System.in.read();
    }

    @Override
    public String interact(String request) {
      return directory.getFileName() + " " + request;
    }

    @Override
    public String read(String request) {
      final Request call = AgentJson.decode(request, Request.class);
      if (Files.exists(directory.resolve("hold"))) {
        try {
          Files.createFile(directory.resolve("reading"));
          new CountDownLatch(1).await(30, TimeUnit.SECONDS);
        } catch (final IOException failure) {
          throw new UncheckedIOException(failure);
        } catch (final InterruptedException interrupted) {
          Thread.currentThread().interrupt();
        }
      }
      final String text = directory.getFileName() + " " + call.revision().orElseThrow();
      return AgentJson.encode(CallToolResult.builder().isError(false).addTextContent(text).build());
    }

    @Override
    public String tools(String request) {
      final Tool tool = Tool.builder("list_categories", Map.<String, Object>of("type", "object"))
          .description(directory.getFileName().toString()).build();
      return AgentJson.encode(ListToolsResult.builder(List.of(tool)).build());
    }

    @Override
    public String execute(String request) {
      throw new AssertionError("Unexpected write");
    }

    @Override
    public String integrate(String request) {
      throw new AssertionError("Unexpected write");
    }

    @Override
    public boolean report(String observation) {
      return true;
    }
  }
}

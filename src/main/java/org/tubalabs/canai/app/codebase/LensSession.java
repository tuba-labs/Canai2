package org.tubalabs.canai.app.codebase;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

/** CBM admits one cache root per account. Serialize native work and serve Lens from a copy. */
@Component
class LensSession {
  private final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
      .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(1)).build();
  private volatile BoardBaseDbo owner;
  private Process process;
  private URI address;
  private volatile long lastUse;

  synchronized void index(CodebaseProject project, CodebaseCli cli) throws IOException {
    stop();
    cli.index(project);
  }

  synchronized JsonNode query(CodebaseProject project, CodebaseCli cli, GraphQuery query)
      throws IOException {
    stop();
    return cli.query(project, query);
  }

  synchronized byte[] read(BoardBaseDbo board, CodebaseProject project, String route, byte[] body)
      throws IOException {
    try {
      if (!board.equals(owner) || !process.isAlive()) {
        stop();
        start(board, project);
      }
      lastUse = System.nanoTime();
      final HttpRequest.Builder request = HttpRequest.newBuilder(address.resolve(route))
          .timeout(Duration.ofSeconds(20));
      if (body.length > 0) {
        request.header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
      }
      final HttpResponse<byte[]> response =
          client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      if (response.statusCode() != 200 || !process.isAlive()) {
        throw new IOException("Lens request unavailable.");
      }
      return response.body();
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Lens interrupted.", interrupted);
    }
  }

  private void start(BoardBaseDbo board, CodebaseProject project)
      throws IOException, InterruptedException {
    final Path cache = project.root().resolve("lens");
    Files.createDirectories(cache);
    if (!cache.toRealPath().equals(cache)) {
      throw new IOException("Invalid Lens cache.");
    }
    Files.copy(project.cache().resolve("canai.db"), cache.resolve("canai.db"),
        StandardCopyOption.REPLACE_EXISTING);
    final int port;
    try (final ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      port = socket.getLocalPort();
    }
    address = URI.create("http://127.0.0.1:" + port + "/");
    final ProcessBuilder builder = project.command("--ui=true", "--port=" + port);
    builder.environment().put("CBM_CACHE_DIR", cache.toString());
    process = builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    try {
      final HttpRequest probe = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(1))
          .build();
      for (int attempt = 0; attempt < 60 && process.isAlive(); attempt++) {
        try {
          if (client.send(probe, HttpResponse.BodyHandlers.ofString()).body()
              .contains("CBM Lens")) {
            owner = board;
            return;
          }
        } catch (final java.net.ConnectException connecting) {
          Thread.sleep(150);
        }
      }
      throw new IOException("CBM Lens could not start.");
    } finally {
      if (owner == null) {
        stop();
      }
    }
  }

  void close(BoardBaseDbo board) {
    if (board.equals(owner)) {
      synchronized (this) {
        if (board.equals(owner)) {
          stop();
        }
      }
    }
  }

  @Scheduled(fixedDelay = 15000)
  void expire() {
    if (owner != null && System.nanoTime() - lastUse > TimeUnit.MINUTES.toNanos(2)) {
      synchronized (this) {
        if (System.nanoTime() - lastUse > TimeUnit.MINUTES.toNanos(2)) {
          stop();
        }
      }
    }
  }

  @PreDestroy
  synchronized void stop() {
    if (process != null) {
      try {
        process.getOutputStream().close();
        process.waitFor(5, TimeUnit.SECONDS);
      } catch (final InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      } catch (final IOException closed) {
        // The native client may already have exited.
      } finally {
        if (process.isAlive()) {
          process.destroyForcibly();
        }
        process = null;
        owner = null;
      }
    }
  }
}

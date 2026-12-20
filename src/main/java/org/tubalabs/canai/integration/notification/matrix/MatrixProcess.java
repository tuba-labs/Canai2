package org.tubalabs.canai.integration.notification.matrix;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
final class MatrixProcess implements MatrixClient {
  private static final List<String> SCRIPTS = List.of("send.cjs", "crypto.cjs", "state.cjs");
  private final CanaiRuntimeDirectory runtime;
  private final ObjectMapper json;
  private final List<ReentrantLock> locks = Stream.generate(ReentrantLock::new).limit(64).toList();

  @Override
  public Response submit(Request request) {
    if (request.managed()) {
      // MatrixSessions holds this device's lock through process shutdown.
      return run(request.directory().orElseThrow(), request);
    }
    final int hash = request.destination().device().toLowerCase(Locale.ROOT).hashCode();
    final ReentrantLock lock = locks.get(Math.floorMod(hash, locks.size()));
    lock.lock();
    try {
      return run(runtime.path().resolve("notifications/matrix"), request);
    } finally {
      lock.unlock();
    }
  }

  private Response run(Path root, Request request) {
    try {
      new RepositoryFiles(runtime.path()).requireDirectory(root);
      return launch(root, request);
    } catch (final IOException failure) {
      return Response.failure(DeliveryFeedback.SETUP);
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return Response.failure(DeliveryFeedback.NETWORK);
    }
  }

  private Response launch(Path root, Request request) throws IOException, InterruptedException {
    final Path scripts = Files.createTempDirectory(root, "client-");
    try {
      for (final String name : SCRIPTS) {
        try (final InputStream input = new ClassPathResource("matrix/" + name).getInputStream()) {
          Files.copy(input, scripts.resolve(name));
        }
      }
      final Path entry = scripts.resolve("send.cjs");
      final ProcessBuilder builder = new ProcessBuilder("node", entry.toString())
          .directory(root.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
      builder.environment().keySet().removeIf(name ->
          !List.of("PATH", "SYSTEMROOT", "TMP", "TEMP", "NODE_EXTRA_CA_CERTS")
              .contains(name.toUpperCase(Locale.ROOT)));
      return exchange(builder.start(), request);
    } finally {
      for (final String name : SCRIPTS) {
        Files.deleteIfExists(scripts.resolve(name));
      }
      Files.deleteIfExists(scripts);
    }
  }

  private Response exchange(Process process, Request request)
      throws IOException, InterruptedException {
    try {
      try (final OutputStream input = process.getOutputStream()) {
        json.writeValue(input, request);
      }
      if (!process.waitFor(90, TimeUnit.SECONDS)) {
        return Response.failure(DeliveryFeedback.NETWORK);
      }
      if (process.exitValue() != 0) {
        return Response.failure(DeliveryFeedback.SETUP);
      }
      try (final InputStream output = process.getInputStream()) {
        return json.readValue(output, Response.class);
      }
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly().waitFor();
      }
    }
  }
}

package org.tubalabs.canai.integration.notification.matrix;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixNodeSelection;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
final class MatrixProcess implements MatrixClient, MatrixLogin, MatrixDiscovery, MatrixSdkVerifier {
  private static final List<String> SCRIPTS = List.of(
      "send.cjs", "connect.cjs", "api.cjs", "crypto.cjs", "devices.cjs", "state.cjs",
      "verify.cjs");
  private final CanaiRuntimeDirectory runtime;
  private final ObjectMapper json;
  private final MatrixNodeSelection selection;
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

  @Override
  public DeliveryFeedback refresh(Path directory, MatrixAddress destination) {
    final Response result = run(directory, new Review(destination, true, true));
    return DeliveryFeedback.valueOf(result.code());
  }

  private record Review(MatrixAddress destination, boolean managed, boolean review) {
  }

  private Response run(Path root, Object request) {
    try {
      new RepositoryFiles(runtime.path()).requireDirectory(root);
      return launch(root, selection.sdk(), "send.cjs", request, Response.class,
          Response.failure(DeliveryFeedback.NETWORK));
    } catch (final IOException failure) {
      return Response.failure(DeliveryFeedback.SETUP);
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return Response.failure(DeliveryFeedback.NETWORK);
    }
  }

  @Override
  public Reply check(Path root, Credentials credentials) {
    try {
      return launch(root, selection.sdk(), "connect.cjs", credentials, Reply.class,
          new Reply("NETWORK", null));
    } catch (final IOException failure) {
      return new Reply("NODE", null);
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return new Reply("NETWORK", null);
    }
  }

  @Override
  public boolean loads(Path sdk) {
    try {
      return launch(sdk.getParent(), sdk, "verify.cjs", sdk.toString(), Boolean.class, false);
    } catch (final IOException failure) {
      return false;
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private <T> T launch(Path root, Path sdk, String script, Object request, Class<T> type,
      T timeout) throws IOException, InterruptedException {
    final Path scripts = Files.createTempDirectory(root, "client-");
    try {
      for (final String name : SCRIPTS) {
        try (final InputStream input = new ClassPathResource("matrix/" + name).getInputStream()) {
          Files.copy(input, scripts.resolve(name));
        }
      }
      final Path entry = scripts.resolve(script);
      final ProcessBuilder builder = new ProcessBuilder(selection.command(sdk),
          entry.toString())
          .directory(root.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
      builder.environment().keySet().removeIf(name ->
          !List.of("PATH", "SYSTEMROOT", "TMP", "TEMP", "NODE_EXTRA_CA_CERTS")
              .contains(name.toUpperCase(Locale.ROOT)));
      builder.environment().put("CANAI_MATRIX_ROOT",
          runtime.path().resolve("notifications/matrix").toString());
      return exchange(builder.start(), request, type, timeout);
    } finally {
      for (final String name : SCRIPTS) {
        Files.deleteIfExists(scripts.resolve(name));
      }
      Files.deleteIfExists(scripts);
    }
  }

  private <T> T exchange(Process process, Object request, Class<T> type, T timeout)
      throws IOException, InterruptedException {
    try {
      // Drain stdout concurrently so a long access token cannot fill the process pipe.
      final FutureTask<T> reply = new FutureTask<>(() -> {
        try (final InputStream output = process.getInputStream()) {
          return json.readValue(output, type);
        }
      });
      Thread.startVirtualThread(reply);
      try (final OutputStream input = process.getOutputStream()) {
        json.writeValue(input, request);
      }
      if (!process.waitFor(90, TimeUnit.SECONDS)) {
        return timeout;
      }
      if (process.exitValue() != 0) {
        throw new IOException("Matrix helper failed.");
      }
      return reply.get();
    } catch (final ExecutionException failure) {
      throw new IOException("Invalid private Matrix response.");
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly().waitFor();
      }
    }
  }
}

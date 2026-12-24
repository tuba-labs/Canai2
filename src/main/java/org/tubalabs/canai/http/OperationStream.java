package org.tubalabs.canai.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.util.OptionalInt;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.tools.ProgressReporter;

/** One request owns the response, even if the client leaves during the exchange. */
@Slf4j
@RequiredArgsConstructor
public final class OperationStream {
  private final ObjectMapper json;
  private final String failureMessage;
  private final BlockingQueue<Event> events = new ArrayBlockingQueue<>(32);

  public void write(HttpServletResponse response,
      Function<Consumer<HarnessProgress>, ResponseEntity<?>> operation) {
    writeProgress(response, progress -> operation.apply(
        update -> progress.update(update.percent(), update.message())));
  }

  void writeProgress(HttpServletResponse response,
      Function<ProgressReporter, ResponseEntity<?>> operation) {
    response.setContentType(MediaType.APPLICATION_NDJSON_VALUE);
    final CompletableFuture<Void> finished = CompletableFuture
        .supplyAsync(() -> operation.apply(this::update), Thread::startVirtualThread)
        .handle(this::terminal)
        .thenAccept(events::add);
    try {
      deliver(response.getOutputStream());
    } catch (final IOException e) {
      log.debug("Operation client disconnected", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      // Keep the write in the request drain until the exchange has been recorded.
      finished.join();
    }
  }

  private synchronized void update(OptionalInt percent, String message) {
    // Reserve a slot for the terminal event without blocking stdout on a slow reader.
    if (events.remainingCapacity() > 1) {
      final Integer value = percent.isPresent() ? percent.getAsInt() : null;
      events.add(new Progress("progress", value, message));
    }
  }

  private Event terminal(ResponseEntity<?> response, Throwable failure) {
    if (failure != null) {
      log.warn("Unexpected operation failure", failure);
      return new Failure("error", failureMessage);
    }
    if (response.getStatusCode() == HttpStatus.OK && response.getBody() != null) {
      return new Result("result", response.getBody());
    }
    if (response.getBody() instanceof FieldFailure error) {
      return error;
    }
    return new Failure("error", response.getBody() instanceof String message
        ? message : failureMessage);
  }

  private void deliver(OutputStream output) throws IOException, InterruptedException {
    Event event;
    do {
      event = events.take();
      output.write(json.writeValueAsBytes(event));
      output.write('\n');
      output.flush();
    } while (event instanceof Progress);
  }

  private sealed interface Event {
  }

  private record Progress(String type, Integer progress, String message) implements Event {
  }

  private record Result(String type, Object result) implements Event {
  }

  private record Failure(String type, String message) implements Event {
  }

  record FieldFailure(String type, String message, String field) implements Event {
    FieldFailure(String message, String field) {
      this("error", message, field);
    }
  }
}

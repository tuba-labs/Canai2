package org.tubalabs.canai.http.ticket;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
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
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

/** One request owns the response, even if the client leaves during the exchange. */
@Slf4j
@RequiredArgsConstructor
final class RewriteStream {
  private final ObjectMapper json;
  private final BlockingQueue<Event> events = new ArrayBlockingQueue<>(32);

  void write(HttpServletResponse response,
      Function<Consumer<HarnessProgress>, ResponseEntity<?>> rewrite) {
    response.setContentType(MediaType.APPLICATION_NDJSON_VALUE);
    final CompletableFuture<Void> finished = CompletableFuture
        .supplyAsync(() -> rewrite.apply(this::update), Thread::startVirtualThread)
        .handle(this::terminal)
        .thenAccept(events::add);
    try {
      deliver(response.getOutputStream());
    } catch (final IOException e) {
      log.debug("Rewrite client disconnected", e);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      // Keep the write in the request drain until the exchange has been recorded.
      finished.join();
    }
  }

  private synchronized void update(HarnessProgress update) {
    // Reserve a slot for the terminal event without blocking stdout on a slow reader.
    if (events.remainingCapacity() > 1) {
      events.add(new Progress("progress", update.percent().isPresent()
          ? update.percent().getAsInt() : null, update.message()));
    }
  }

  private Event terminal(ResponseEntity<?> response, Throwable failure) {
    if (failure != null) {
      log.warn("Unexpected rewrite failure", failure);
      return new Failure("error", "Could not rewrite the ticket.");
    }
    if (response.getStatusCode() == HttpStatus.BAD_REQUEST) {
      return new Failure("error", "Check the ticket before rewriting.");
    }
    if (response.getBody() instanceof PromptReply.Rewrite result) {
      return new Result("result", result);
    }
    return new Failure("error", response.getBody() instanceof String message
        ? message : "Could not rewrite the ticket.");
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

  private record Result(String type, PromptReply.Rewrite result) implements Event {
  }

  private record Failure(String type, String message) implements Event {
  }
}

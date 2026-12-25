package org.tubalabs.canai.app.agent;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.HarnessRequest.ResponseText;
import org.tubalabs.canai.integration.ai.HarnessSteering;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;

/** One turn. Retain accepted events for a new owner until it records the final response. */
@RequiredArgsConstructor
public final class SteeringChannel implements ResponseText {
  private final Consumer<Message> save;
  private final List<Message> messages = new ArrayList<>();
  private final Set<UUID> submissions = new HashSet<>();
  private volatile HarnessSteering input;
  private volatile boolean closed;

  public record File(UUID id, String name, String mimeType, long size) {}

  public record Post(UUID submission, String user, String text, List<File> files, String input) {}

  public record Message(UUID id, String user, String text, List<File> files,
                        OffsetDateTime created, boolean assistant) {}

  public record State(boolean listening, List<Message> messages) {}

  @Override
  public void append(String id, String delta) {
    // Provisional text belongs to the structured final response.
  }

  @Override
  public synchronized void steering(HarnessSteering steering) {
    input = steering;
  }

  public boolean listening() {
    final HarnessSteering current = input;
    return !closed && current != null && current.listening();
  }

  public synchronized State state() {
    return new State(listening(), List.copyOf(messages));
  }

  public synchronized void close() {
    closed = true;
  }

  public synchronized CompletableFuture<Delivery> send(Post post) {
    if (!listening()) {
      return CompletableFuture.completedFuture(Delivery.REJECTED);
    }
    if (!submissions.add(post.submission())) {
      return CompletableFuture.completedFuture(Delivery.UNCONFIRMED);
    }
    final CompletableFuture<Delivery> result = new CompletableFuture<>();
    input.send(post.input(), delivery -> {
      synchronized (this) {
        if (closed || result.isDone()) {
          result.complete(Delivery.UNCONFIRMED);
          return;
        }
        if (delivery == Delivery.UNSUPPORTED) {
          closed = true;
        }
        if (delivery == Delivery.ACCEPTED) {
          record(new Message(post.submission(), post.user(), post.text(), post.files(),
              OffsetDateTime.now(ZoneOffset.UTC), false));
        }
        result.complete(delivery);
      }
    });
    return result.completeOnTimeout(Delivery.UNCONFIRMED, 20, TimeUnit.SECONDS);
  }

  @Override
  public synchronized void reply(String text) {
    if (!messages.isEmpty()) {
      assistant(text);
    }
  }

  synchronized void assistant(String text) {
    if (!closed) {
      record(new Message(UUID.randomUUID(), "AI", text, List.of(),
          OffsetDateTime.now(ZoneOffset.UTC), true));
    }
  }

  private void record(Message message) {
    messages.add(message);
    save.accept(message);
  }
}

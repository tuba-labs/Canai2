package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.integration.ai.HarnessSteering;

/** Only the session reader consumes RPC responses. Never retry a write. */
@RequiredArgsConstructor
final class CodexSteering implements HarnessSteering, AutoCloseable {
  private final CodexStdio rpc;
  private final UUID thread;
  private final String turn;
  private final Map<String, Consumer<Delivery>> pending = new ConcurrentHashMap<>();
  private volatile boolean closed;

  @Override
  public boolean listening() {
    return !closed;
  }

  @Override
  public void send(String input, Consumer<Delivery> receipt) {
    final String id = UUID.randomUUID().toString();
    pending.put(id, receipt);
    if (closed) {
      finish(id, Delivery.REJECTED);
      return;
    }
    CompletableFuture.delayedExecutor(15, TimeUnit.SECONDS)
        .execute(() -> finish(id, Delivery.UNCONFIRMED));
    Thread.startVirtualThread(() -> {
      try {
        synchronized (rpc) {
          if (!closed && pending.containsKey(id)) {
            rpc.write(Map.of("id", id, "method", "turn/steer", "params",
                Map.of("threadId", thread, "expectedTurnId", turn,
                    "input", List.of(Map.of("type", "text", "text", input)))));
          }
        }
      } catch (final IOException failure) {
        finish(id, Delivery.UNCONFIRMED);
      }
    });
  }

  void accept(JsonNode event) {
    final String id = event.path("id").textValue();
    if (id == null || !pending.containsKey(id)) {
      return;
    }
    final JsonNode code = event.path("error").path("code");
    if (!event.has("error") && turn.equals(event.path("result").path("turnId").textValue())) {
      finish(id, Delivery.ACCEPTED);
    } else if (!event.has("result") && code.isInt()) {
      finish(id, code.intValue() == -32601 ? Delivery.UNSUPPORTED : Delivery.REJECTED);
    } else {
      finish(id, Delivery.UNCONFIRMED);
    }
  }

  private void finish(String id, Delivery delivery) {
    final Consumer<Delivery> receipt = pending.remove(id);
    if (receipt != null) {
      receipt.accept(delivery);
    }
  }

  @Override
  public void close() {
    closed = true;
    pending.keySet().forEach(id -> finish(id, Delivery.UNCONFIRMED));
  }
}

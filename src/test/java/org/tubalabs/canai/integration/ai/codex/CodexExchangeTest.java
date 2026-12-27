package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.integration.ai.HarnessInteraction;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Output;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Setup;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Subscription;

class CodexExchangeTest {
  private final CodexStdio rpc = mock(CodexStdio.class);
  private final ObjectNode empty = JsonNodeFactory.instance.objectNode();
  private final Setup setup = new Setup(empty, empty, Map.of(
      "item/completed", new Subscription(Set.of(), false),
      "future/event", new Subscription(Set.of("future"), true)), empty);

  @Test
  void applicationSelectsFullEventsOrIdentityRegardlessOfMethod() {
    final List<JsonNode> events = new ArrayList<>();
    final HarnessInteraction channel = new HarnessInteraction(setup, input -> {
      events.add(input.event().deepCopy());
      return new Output(input.state(), Map.of(), Map.of(), true);
    }, (items, decision) -> {});
    try (final CodexExchange exchange = new CodexExchange(rpc, channel, UUID.randomUUID(), "t")) {
      final ObjectNode event = empty.objectNode().put("method", "item/completed");
      final ObjectNode item = event.putObject("params").putObject("item")
          .put("type", "other").put("id", "id").put("output", "large");
      exchange.observe(event);
      event.put("method", "future/event");
      exchange.observe(event);
      item.put("type", "future");
      exchange.observe(event);
    }
    assertThat(events).hasSize(2);
    assertThat(events.getFirst().at("/params/item/output").asText()).isEqualTo("large");
    assertThat(events.getLast().at("/params/item/id").asText()).isEqualTo("id");
    assertThat(events.getLast().at("/params/item/output").isMissingNode()).isTrue();
    verifyNoInteractions(rpc);
  }

  @Test
  @Timeout(5)
  void stoppingDuringHandoverDiscardsALateResponse() throws Exception {
    final CompletableFuture<Void> started = new CompletableFuture<>();
    final CompletableFuture<Output> reply = new CompletableFuture<>();
    final HarnessInteraction channel = new HarnessInteraction(setup, input -> {
      started.complete(null);
      return reply.join();
    }, (items, decision) -> assertThat(items).isEmpty());
    final CodexExchange exchange = new CodexExchange(rpc, channel, UUID.randomUUID(), "t");
    final CompletableFuture<Boolean> sent = CompletableFuture.supplyAsync(
        () -> exchange.request(empty), Thread::startVirtualThread);
    try {
      started.get(2, TimeUnit.SECONDS);
      CompletableFuture.runAsync(exchange::close, Thread::startVirtualThread)
          .get(2, TimeUnit.SECONDS);
    } finally {
      reply.complete(new Output(empty, Map.of(UUID.randomUUID(), empty), Map.of("id", 7), true));
    }
    assertThat(sent.get(2, TimeUnit.SECONDS)).isTrue();
    verifyNoInteractions(rpc);
  }
}

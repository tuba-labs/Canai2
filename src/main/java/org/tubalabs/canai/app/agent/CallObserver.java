package org.tubalabs.canai.app.agent;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessSteering;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.ToolApproval;

final class CallObserver {
  private final AgentClient client;
  private final String id;
  private final HarnessRequest request;
  private int offset;
  private int media;
  private boolean connected;
  private HarnessProgress last;

  CallObserver(AgentClient client, UUID id, HarnessRequest request) {
    this.client = client;
    this.id = id.toString();
    this.request = request;
  }

  boolean detach() {
    if (request.continuation() == null || !client.detachingCalls()) {
      return false;
    }
    client.service().detachCall(client.owner(), id);
    return true;
  }

  void update(AgentObservation run) {
    final AgentServiceMBean api = client.service();
    final CallEvents.Update update = AgentJson.decode(api.events(client.owner(), id, offset),
        CallEvents.Update.class);
    request.responseText().filter(HarnessRequest.ResponseText::interactiveMcp)
        .ifPresent(listener -> listener.approvals(
            update.approvals() == null ? List.of() : update.approvals().stream()
                .map(value -> AgentJson.convert(value, ToolApproval.class)).toList(),
            (key, allow) -> api.decideMcp(client.owner(), id, key.toString(), allow)));
    if (!connected && run.listening()) {
      connected = true;
      request.responseText().ifPresent(listener -> listener.steering(steering(run)));
    }
    if (!update.text().isEmpty()) {
      request.responseText().ifPresent(listener -> listener.append(update.key(), update.text()));
    }
    offset = update.next();
    update.progress().filter(value -> !value.equals(last)).ifPresent(value -> {
      last = value;
      request.progress().accept(value);
    });
    while (media < update.formats().size()) {
      final int index = media++;
      request.media().ifPresent(sink -> sink.accept(update.formats().get(index),
          new ByteArrayInputStream(api.media(client.owner(), id, index))));
    }
  }

  void message(SteeringChannel.Message message) {
    if (message.assistant()) {
      request.responseText().ifPresent(listener -> listener.reply(message.id(), message.text()));
    }
  }

  private HarnessSteering steering(AgentObservation run) {
    return (text, receipt) -> Thread.startVirtualThread(() -> {
      final SteeringChannel.Post post = new SteeringChannel.Post(UUID.randomUUID(), "", "",
          List.of(), text);
      final Delivery delivery;
      try {
        delivery = run.steer(post);
      } catch (final RuntimeException unavailable) {
        receipt.accept(Delivery.UNCONFIRMED);
        return;
      }
      receipt.accept(delivery);
    });
  }
}

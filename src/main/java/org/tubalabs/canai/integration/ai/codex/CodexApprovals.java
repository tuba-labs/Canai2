package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessRequest.ResponseText;
import org.tubalabs.canai.integration.ai.ToolApproval;
import org.tubalabs.canai.integration.ai.ToolApproval.Command;

/** The reader keeps draining notifications, including withdrawal, while a human decides. */
final class CodexApprovals implements AutoCloseable {
  private final CodexStdio rpc;
  private final ResponseText listener;
  private final String thread;
  private final String turn;
  private final Map<String, JsonNode> calls = new HashMap<>();
  private final Set<JsonNode> seen = new HashSet<>();
  private final Set<String> completed = new HashSet<>();
  private final Set<Command> declined = new HashSet<>();
  private final Map<UUID, CodexConfirmation> pending = new LinkedHashMap<>();
  private boolean closed;

  CodexApprovals(CodexStdio rpc, ResponseText listener, UUID thread, String turn) {
    this.rpc = rpc;
    this.listener = listener;
    this.thread = thread.toString();
    this.turn = turn;
  }

  boolean request(JsonNode message) {
    final JsonNode params = message.path("params");
    final JsonNode id = message.path("id");
    // Standalone server elicitations can omit turnId. Require a matching live call then.
    final boolean correlated = "mcpServer/elicitation/request".equals(message.path("method").asText())
        && !params.hasNonNull("turnId") && calls.values().stream()
            .filter(item -> item.path("server").equals(params.path("serverName"))).count() == 1;
    if (!thread.equals(params.path("threadId").textValue())
        || !correlated && !turn.equals(params.path("turnId").textValue())
        || !(id.isIntegralNumber() || id.isTextual() && !id.textValue().isBlank())) {
      return false;
    }
    final boolean command = CodexCommandApproval.METHOD.equals(message.path("method").textValue())
        && listener.interactiveCommands();
    final CodexConfirmation confirmation = command ? CodexCommandApproval.parse(id, params)
        : CodexConfirmation.mcp(message, calls);
    if (!command && confirmation == null) {
      return false;
    }
    synchronized (this) {
      if (closed) {
        return true;
      }
      if (!seen.add(id)) {
        // An identical retransmission needs no reply. A changed invocation under a live
        // RPC id would let the user approve different arguments from the ones displayed.
        if (!command || !pending.values().removeIf(prior -> prior.id().equals(id)
            && !sameCommand(prior, confirmation))) {
          return true;
        }
        reply(id, CodexCommandApproval.DECLINE);
      } else if (command && (confirmation == null || completed.contains(confirmation.item())
          || declined.contains(confirmation.prompt().command()))) {
        reply(id, CodexCommandApproval.DECLINE);
        return true;
      } else {
        pending.put(confirmation.prompt().id(), confirmation);
      }
    }
    publish();
    return true;
  }

  private static boolean sameCommand(CodexConfirmation prior, CodexConfirmation next) {
    return next != null && next.item().equals(prior.item())
        && next.prompt().command().equals(prior.prompt().command())
        && next.prompt().action().equals(prior.prompt().action());
  }

  void observe(JsonNode event) {
    final JsonNode params = event.path("params");
    if (!thread.equals(params.path("threadId").textValue())) {
      return;
    }
    final String method = event.path("method").asText();
    if ("serverRequest/resolved".equals(method)) {
      withdraw(params.path("requestId"), "");
    } else if (turn.equals(params.path("turnId").textValue())) {
      final JsonNode item = params.path("item");
      final String key = item.path("id").asText("");
      if ("commandExecution".equals(item.path("type").textValue()) && !key.isBlank()
          && "item/completed".equals(method)) {
        completed.add(key);
        withdraw(null, key);
      } else if ("mcpToolCall".equals(item.path("type").textValue()) && !key.isBlank()) {
        if ("item/started".equals(method)) {
          calls.put(key, item);
        } else if ("item/completed".equals(method)) {
          calls.remove(key);
          withdraw(null, key);
        }
      }
    }
  }

  private void withdraw(JsonNode id, String item) {
    synchronized (this) {
      if (!pending.values().removeIf(value -> value.id().equals(id)
          || !item.isEmpty() && item.equals(value.item()))) {
        return;
      }
    }
    publish();
  }

  private void publish() {
    final List<ToolApproval> prompts;
    synchronized (this) {
      prompts = pending.values().stream().map(CodexConfirmation::prompt).toList();
    }
    listener.approvals(prompts, this::decide);
  }

  private boolean decide(UUID key, boolean allow) {
    synchronized (this) {
      final CodexConfirmation confirmation = pending.remove(key);
      if (confirmation == null) {
        return false;
      }
      if (!allow && confirmation.prompt().command() != null) {
        declined.add(confirmation.prompt().command());
      }
      reply(confirmation.id(), allow ? confirmation.accept() : confirmation.decline());
    }
    // Both consumers remove the decided request locally. Only the reader publishes
    // snapshots so a late decision cannot overwrite a newer request.
    return true;
  }

  private void reply(JsonNode id, Map<String, ?> result) {
    try {
      rpc.write(Map.of("id", id, "result", result));
    } catch (final IOException failure) {
      throw new AgentException("Tool decision delivery unconfirmed.", failure);
    }
  }

  @Override
  public void close() {
    synchronized (this) {
      closed = true;
      pending.clear();
    }
    publish();
  }
}

package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Input;
import org.tubalabs.canai.integration.ai.ToolApproval.Command;

/** The application interprets one provider event or one human decision at a time. */
record CodexApprovalState(boolean commands, Map<String, JsonNode> calls, Set<JsonNode> seen,
                          Set<String> completed, Set<Command> declined,
                          Map<UUID, CodexConfirmation> pending) {
  CodexApprovalState(boolean commands) {
    this(commands, new HashMap<>(), new HashSet<>(), new HashSet<>(), new HashSet<>(),
        new LinkedHashMap<>());
  }

  boolean request(Input input, Map<String, Object> reply) {
    final JsonNode message = input.event();
    final JsonNode params = message.path("params");
    final JsonNode id = message.path("id");
    // Standalone server elicitations can omit turnId. Require a matching live call then.
    final String method = message.path("method").asText();
    final boolean correlated = "mcpServer/elicitation/request".equals(method)
        && !params.hasNonNull("turnId") && calls.values().stream()
            .filter(item -> item.path("server").equals(params.path("serverName"))).count() == 1;
    if (!input.thread().equals(params.path("threadId").textValue())
        || !correlated && !input.turn().equals(params.path("turnId").textValue())
        || !(id.isIntegralNumber() || id.isTextual() && !id.textValue().isBlank())) {
      return false;
    }
    final boolean command = commands && CodexCommandApproval.METHOD.equals(method);
    final CodexConfirmation confirmation = command ? CodexCommandApproval.parse(id, params)
        : CodexConfirmation.mcp(message, calls);
    if (!command && confirmation == null) {
      return false;
    }
    if (!seen.add(id)) {
      // A retransmission needs no reply. Invalidate an altered invocation under a live ID.
      if (!command || !pending.values().removeIf(prior -> prior.id().equals(id)
          && !sameCommand(prior, confirmation))) {
        return true;
      }
    } else if (!command || confirmation != null && !completed.contains(confirmation.item())
        && !declined.contains(confirmation.prompt().command())) {
      pending.put(confirmation.prompt().id(), confirmation);
      return true;
    }
    reply.put("id", id);
    reply.put("result", CodexCommandApproval.DECLINE);
    return true;
  }

  private static boolean sameCommand(CodexConfirmation prior, CodexConfirmation next) {
    return next != null && next.item().equals(prior.item())
        && next.prompt().command().equals(prior.prompt().command())
        && next.prompt().action().equals(prior.prompt().action());
  }

  void observe(Input input) {
    final JsonNode event = input.event();
    final JsonNode params = event.path("params");
    if (!input.thread().equals(params.path("threadId").textValue())) {
      return;
    }
    final String method = event.path("method").asText();
    if ("serverRequest/resolved".equals(method)) {
      pending.values().removeIf(value -> value.id().equals(params.path("requestId")));
    } else if (input.turn().equals(params.path("turnId").textValue())) {
      final JsonNode item = params.path("item");
      final String key = item.path("id").asText("");
      if (key.isBlank()) {
        return;
      }
      if ("item/started".equals(method)) {
        calls.put(key, item);
      } else if ("item/completed".equals(method)) {
        if ("commandExecution".equals(item.path("type").textValue())) {
          completed.add(key);
        }
        calls.remove(key);
        pending.values().removeIf(value -> key.equals(value.item()));
      }
    }
  }

  boolean decide(UUID key, boolean allow, Map<String, Object> reply) {
    final CodexConfirmation confirmation = pending.remove(key);
    if (confirmation == null) {
      return false;
    }
    if (!allow && confirmation.prompt().command() != null) {
      declined.add(confirmation.prompt().command());
    }
    reply.put("id", confirmation.id());
    reply.put("result", allow ? confirmation.accept() : confirmation.decline());
    return true;
  }
}

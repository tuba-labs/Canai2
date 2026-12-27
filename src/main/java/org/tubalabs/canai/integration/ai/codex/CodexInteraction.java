package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessInteraction;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Input;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Output;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Setup;
import org.tubalabs.canai.integration.ai.HarnessInteraction.Subscription;
import org.tubalabs.canai.integration.ai.HarnessRequest.ResponseText;
import org.tubalabs.canai.integration.ai.ToolApproval;

/** Canai builds the launch options and handles events for both managed and standalone chats. */
public final class CodexInteraction {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private CodexInteraction() {
  }

  public static Setup setup(boolean commands) {
    final ObjectNode capabilities = JSON.createObjectNode().put("experimentalApi", true);
    final ObjectNode settings = JSON.createObjectNode().put("approvalsReviewer", "user");
    settings.putObject("approvalPolicy").putObject("granular")
        .put("sandbox_approval", commands).put("rules", commands).put("skill_approval", false)
        .put("request_permissions", false).put("mcp_elicitations", true);
    return new Setup(capabilities, settings, Map.of(
        "item/started", new Subscription(Set.of("mcpToolCall"), false),
        // Withdraw by identity without forwarding potentially large command output or media.
        "item/completed", new Subscription(Set.of("mcpToolCall", "commandExecution"), true),
        "serverRequest/resolved", new Subscription(Set.of(), false)),
        JSON.valueToTree(new CodexApprovalState(commands)));
  }

  static HarnessInteraction local(ResponseText listener, boolean commands) {
    return new HarnessInteraction(setup(commands), CodexInteraction::respond,
        (items, decision) -> listener.approvals(items.values().stream()
            .map(item -> JSON.convertValue(item, ToolApproval.class)).toList(), decision));
  }

  /** All state comes from one live turn. Recomputing a lost callback cannot execute a command. */
  public static Output respond(Input input) {
    final CodexApprovalState state = JSON.convertValue(input.state(), CodexApprovalState.class);
    final Map<String, Object> reply = new LinkedHashMap<>();
    final boolean handled;
    if (input.decision() != null) {
      handled = state.decide(input.decision(), input.allow(), reply);
    } else if (input.event().has("id")) {
      handled = state.request(input, reply);
    } else {
      state.observe(input);
      handled = true;
    }
    final Map<UUID, JsonNode> prompts = new LinkedHashMap<>();
    state.pending().forEach((key, item) -> prompts.put(key, JSON.valueToTree(item.prompt())));
    return new Output(JSON.valueToTree(state), prompts, reply, handled);
  }
}

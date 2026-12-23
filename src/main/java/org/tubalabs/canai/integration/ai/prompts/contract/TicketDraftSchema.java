package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

/** MCP input only. Replies in a live investigation always carry the ordinary answer. */
public final class TicketDraftSchema {
  public static final String GUIDANCE = """
      Use the discussion so far and respect the requested ticket type.
      For one Sequential subtasks ticket, stage one parent with work.type SEQUENTIAL and
      empty scope and resource. In text put shared instructions and template requirements
      before the exact heading `## Ordered subtasks`, then one raw item per line in the
      requested order, without bullets. Never encode the sequence as ticket dependencies.
      Keep IMPLEMENTATION for ordinary changes that merely mention subtasks.
      For a breakdown into independent tickets, stage separate proposals with dependsOn [].
      """;
  private static final ObjectNode SCHEMA = load();

  private TicketDraftSchema() {
  }

  private static ObjectNode load() {
    try {
      return ReplySchema.read("ticket-drafts").json();
    } catch (final IOException missing) {
      throw new IllegalStateException("Missing ticket draft schema.", missing);
    }
  }

  public static ObjectNode input(List<PromptEngineChoice> engines) {
    final ObjectNode schema = SCHEMA.deepCopy();
    if (!engines.isEmpty()) {
      schema.withObject("/$defs/engine").set("enum", ResponseContract.JSON.valueToTree(engines));
    }
    return schema;
  }

  public static Proposals parse(Map<String, Object> arguments) {
    return ResponseContract.JSON.convertValue(arguments, Proposals.class);
  }
}

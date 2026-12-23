package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposals;

/** MCP input only. Replies in a live investigation always carry the ordinary answer. */
public final class TicketDraftSchema {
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

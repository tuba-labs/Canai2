package org.tubalabs.canai.board.ticket.prompts;

import java.util.List;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

public interface PromptService {

  record Prompts(PromptRequestDbo req, PromptResponseDbo resp) {
  }

  PromptRequestDbo savePromptRequest(TicketDbo ticket, PromptType promptType, String request);

  PromptResponseDbo addResponse(
      PromptRequestDbo promptRequestDbo,
      String response,
      EngineChoice usedEngine,
      int inputTokens,
      int cachedInputTokens,
      int outputTokens);

  List<Prompts> getPrompts(TicketDbo ticketDbo);
}

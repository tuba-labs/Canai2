package org.tubalabs.canai.integration.ai.prompts;

import org.tubalabs.canai.board.ticket.TicketDbo;

public interface PromptGeneratorService {

  String generatePrompt(PromptType type, TicketDbo ticket);
}

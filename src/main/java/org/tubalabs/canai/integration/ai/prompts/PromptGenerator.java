package org.tubalabs.canai.integration.ai.prompts;

import org.tubalabs.canai.board.ticket.TicketDbo;

public interface PromptGenerator {

  PromptType type();

  String generatePrompt(TicketDbo dbo);
}

package org.tubalabs.canai.app.ticket.conversation;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Local evidence that this Canai instance received a Codex thread for this execution. */
record TicketSessionDbo(UUID threadId, String boardId, TicketId ticketId, UUID exchange,
                        PromptType operation) {
}

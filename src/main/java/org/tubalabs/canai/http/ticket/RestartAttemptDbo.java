package org.tubalabs.canai.http.ticket;

import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.http.ticket.TicketDraftSession.Key;

record RestartAttemptDbo(Key draft, int position, TicketPromptAttempt attempt) {
}

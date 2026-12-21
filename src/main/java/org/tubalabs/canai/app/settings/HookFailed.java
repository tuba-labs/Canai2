package org.tubalabs.canai.app.settings;

import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketId;

public record HookFailed(String board, String boardName, TicketId ticket, TicketHook hook,
                         long version) {
}

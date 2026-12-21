package org.tubalabs.canai.app.usage;

import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

public record QueueChange(String board, TicketGitRepoStorage store, TicketTimeDbo event) {
}

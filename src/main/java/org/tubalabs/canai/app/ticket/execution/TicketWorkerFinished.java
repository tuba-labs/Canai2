package org.tubalabs.canai.app.ticket.execution;

import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

public record TicketWorkerFinished(BoardBaseDbo board, TicketGitRepoStorage store, TicketId id) {
}

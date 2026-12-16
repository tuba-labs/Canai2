package org.tubalabs.canai.board.ticket.persistence;

import org.tubalabs.canai.board.ticket.TicketId;

record ActiveReleaseDbo(TicketId ticketId, int memberCount) {
}

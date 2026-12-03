package org.tubalabs.canai.board.ticket.persistence;

import lombok.experimental.StandardException;

/**
 * Persisted data needs attention before the affected record can be used.
 */
@StandardException
public class TicketDataException extends TicketStorageException {
}

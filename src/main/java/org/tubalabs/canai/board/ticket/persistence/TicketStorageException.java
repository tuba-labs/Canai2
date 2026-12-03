package org.tubalabs.canai.board.ticket.persistence;

import lombok.experimental.StandardException;

/**
 * A repository operation failed. An interrupted commit must be inspected before retrying.
 */
@StandardException
public class TicketStorageException extends RuntimeException {
}

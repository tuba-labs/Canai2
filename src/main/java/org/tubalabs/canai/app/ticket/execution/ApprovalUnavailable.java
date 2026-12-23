package org.tubalabs.canai.app.ticket.execution;

import lombok.experimental.StandardException;

/** A safe reason to request a fresh maintenance review before any changes. */
@StandardException
final class ApprovalUnavailable extends RuntimeException {
}

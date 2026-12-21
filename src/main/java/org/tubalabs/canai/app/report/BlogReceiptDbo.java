package org.tubalabs.canai.app.report;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;

/** Confirmed article push. Website deployment and channel delivery are independent. */
public record BlogReceiptDbo(TicketId ticket, int revision, Instant confirmed,
                             ReportSnapshot.Status status, String title, String body,
                             Optional<URI> article) {
}

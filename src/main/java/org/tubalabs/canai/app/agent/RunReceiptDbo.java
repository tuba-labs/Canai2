package org.tubalabs.canai.app.agent;

import java.time.Instant;
import java.util.UUID;

/** Local reservation written before calling an adapter. Remains a tombstone after collection. */
public record RunReceiptDbo(UUID id, String board, String ticket, String fingerprint,
                            Instant deadline) {
}

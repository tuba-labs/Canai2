package org.tubalabs.canai.app.knowledge.audit;

import java.time.Instant;
import java.util.UUID;

/** Pinned inputs for one completed report. The catalog already holds the original bodies. */
public record AuditRunDbo(UUID id, Instant created, String source, String knowledge,
                          int factLimit) {
}

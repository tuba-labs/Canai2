package org.tubalabs.canai.integration.ai.prompts;

import java.util.UUID;

/** Evidence reported by the implementation agent, before any merge-specific checks. */
public record ImplementationVerification(UUID exchange, String sourceRef, String summary) {
}

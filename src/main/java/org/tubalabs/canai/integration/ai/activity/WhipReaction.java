package org.tubalabs.canai.integration.ai.activity;

import java.util.UUID;

/** One progress report, identified independently of its percentage and wording. */
public record WhipReaction(UUID run, long sequence, String text) {
}

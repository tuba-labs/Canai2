package org.tubalabs.canai.integration.ai;

import java.util.OptionalInt;

/** Transient message for the caller of one harness invocation. */
public record HarnessProgress(OptionalInt percent, String message) {
}

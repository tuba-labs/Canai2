package org.tubalabs.canai.integration.ai.export;

import lombok.experimental.StandardException;

/** Public failure reason, safe to return to the chat engine. */
@StandardException
public final class ExportException extends IllegalArgumentException {
}

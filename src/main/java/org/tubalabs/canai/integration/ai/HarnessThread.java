package org.tubalabs.canai.integration.ai;

import java.util.UUID;
import lombok.NonNull;

/** An explicit saved conversation. Never infer a session from a working directory. */
public record HarnessThread(@NonNull UUID id, boolean fork) {
}

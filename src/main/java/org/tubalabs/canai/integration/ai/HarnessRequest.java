package org.tubalabs.canai.integration.ai;

import java.nio.file.Path;
import lombok.NonNull;

/** The caller supplies an existing workspace and a unique run directory for each attempt. */
public record HarnessRequest(
    @NonNull EngineChoice choice,
    @NonNull String prompt,
    @NonNull Path workspace,
    @NonNull Path runDirectory) {
}

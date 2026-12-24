package org.tubalabs.canai.integration.ai;

import lombok.NonNull;

/** Setup data only. The harness creates a new child before submitting the ordinary prompt. */
public record RepositoryFork(@NonNull RepositoryBaseline baseline, @NonNull String update) {
}

package org.tubalabs.canai.integration.ai;

import java.util.UUID;

/** Local receipt for a repository-only conversation. Never reconstructed from ticket history. */
public record RepositoryBaseline(UUID id, String path, String digest, String model) {
}

package org.tubalabs.canai.app.dream;

import java.util.UUID;

public record DreamCheckDbo(UUID run, UUID entry, String revision, String summary) {
}

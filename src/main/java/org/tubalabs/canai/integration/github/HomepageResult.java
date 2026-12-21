package org.tubalabs.canai.integration.github;

import java.util.Optional;

public record HomepageResult(String message, Optional<String> commitUrl) {
}

package org.tubalabs.canai.app.codebase;

import java.util.Optional;

public record CodebaseStatus(boolean enabled, boolean available, String branch, String message,
                             Optional<String> revision) {
  public boolean ready() {
    return revision.isPresent();
  }
}

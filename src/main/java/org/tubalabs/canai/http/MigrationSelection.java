package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;

record MigrationSelection(UUID assessment, Result analysis) {
  static final String KEY = "migrationSelection";

  static Optional<Result> find(HttpSession session, Result current) {
    if (current != null && session.getAttribute(KEY) instanceof MigrationSelection saved
        && saved.assessment().equals(current.id())) {
      return Optional.of(saved.analysis());
    }
    return Optional.empty();
  }
}

package org.tubalabs.canai.app.dream;

import java.util.Optional;

public record DreamEdit(Action action, String revision, String destination, String summary,
                        String content, Optional<String> publication, String instructions) {
  public enum Action {
    ACCEPT, LESSON, REJECT, MOVE, RENAME, MERGE, ACCEPT_ALL, REJECT_ALL
  }
}

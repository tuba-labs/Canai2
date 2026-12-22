package org.tubalabs.canai.board.investigation;

import java.util.UUID;

/** The label stays visible in chat. The evidence is saved separately for the first prompt. */
public record DreamSnapshot(Label label, String evidence) {
  public record Label(UUID run, UUID review, String summary) {
  }
}

package org.tubalabs.canai.app.ticket.advice;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.integration.ai.HarnessProgress;

public record AdviceConversation(List<BlockerMessageDbo> history, Optional<HarnessProgress> live) {
  public String revision() {
    if (history.isEmpty()) {
      return "empty";
    }
    final BlockerMessageDbo last = history.getLast();
    return last.id() + (live.isPresent() ? "-running" : "-finished");
  }
}

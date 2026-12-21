package org.tubalabs.canai.app.ticket.advice;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.HarnessProgress;

public record AdviceConversation(List<Message> history, Optional<HarnessProgress> live) {
  /** Older messages stay visible but cannot authorize a provider session. */
  static AdviceConversation snapshot(List<BlockerMessageDbo> legacy, Optional<Conversation> chat,
      Optional<HarnessProgress> live) {
    final List<Message> messages = new ArrayList<>();
    for (final BlockerMessageDbo row : legacy) {
      messages.add(new Message(row.id(), row.message(), row.answer(), row.error()));
    }
    for (final Conversation.Turn turn : chat.map(Conversation::turns).orElse(List.of())) {
      final Optional<String> answer = turn.attempt().status() == Status.COMPLETED
          ? Optional.of(EvidenceText.safe(turn.answer())) : Optional.empty();
      messages.add(new Message(turn.message().id(), turn.text(), answer, turn.attempt().error()));
    }
    return new AdviceConversation(List.copyOf(messages), live);
  }

  public String revision() {
    if (history.isEmpty()) {
      return "empty";
    }
    return history.getLast().id() + (live.isPresent() ? "-running" : "-finished");
  }

  public record Message(UUID id, String message, Optional<String> answer, Optional<String> error) {
    public boolean pending() {
      return answer.isEmpty() && error.isEmpty();
    }
  }
}

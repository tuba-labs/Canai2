package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.Steering;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;

@Component
public final class TicketSteering {
  private final Map<Key, TicketConversation> active = new ConcurrentHashMap<>();

  void open(Key key, TicketConversation conversation) {
    active.put(key, conversation);
  }

  void close(Key key, TicketConversation conversation) {
    active.remove(key, conversation);
    conversation.close();
  }

  public Optional<Steering> listening(String board, TicketId ticket) {
    return Optional.ofNullable(active.get(new Key(board, ticket)))
        .filter(TicketConversation::listening).map(TicketConversation::target);
  }

  public Delivery send(String board, TicketId ticket, UUID exchange, UUID submission,
      String user, String text, List<TicketAttachmentUpload> uploads) throws IOException {
    final TicketConversation conversation = active.get(new Key(board, ticket));
    if (conversation == null || !conversation.target().exchange().equals(exchange)) {
      return Delivery.REJECTED;
    }
    return conversation.send(submission, user, text, uploads);
  }
}

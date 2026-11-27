package org.tubalabs.canai.board.ticket.comments;

import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketDbo;

public interface CommentService {
  record Response(
      /** The new mutated dbo with the comment added */
      TicketDbo dbo,
      /** The added comment */
      CommentDbo changed) {
  }

  Response addComment(
      @NonNull TicketDbo ticketDbo,
      @NonNull String userId,
      @NonNull String comment);

  Response deleteComment(@NonNull TicketDbo ticketDbo, @NonNull CommentDbo dbo);
}

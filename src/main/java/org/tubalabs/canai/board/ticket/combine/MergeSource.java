package org.tubalabs.canai.board.ticket.combine;

import java.util.List;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Children;

public record MergeSource(TicketDbo ticket, Children children, long sequence) {
  public TicketId id() {
    return ticket.id();
  }

  public List<TicketId> prerequisites() {
    return children.dependsOn();
  }
}

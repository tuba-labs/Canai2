package org.tubalabs.canai.board.ticket.subtask;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record SubtaskProgressDbo(TicketId ticketId, UUID id, int total, int completed, int skipped,
                                 int attempts, Optional<Integer> limit, boolean stopped,
                                 String current, String head, String summary, long sequence,
                                 Optional<UUID> failure, Optional<UUID> pending, int affected,
                                 String checks, Optional<UUID> lastExchange,
                                 Optional<Long> batchStart)
    implements TicketChild {
  public SubtaskProgressDbo {
    batchStart = batchStart == null ? Optional.empty() : batchStart;
  }

  public static final UUID KEY = new UUID(0, 2);

  public int item() {
    return completed + skipped + 1;
  }

  public boolean finished() {
    return stopped || item() > total;
  }

  public int unattempted() {
    return total - completed - skipped - (attempts > 0 ? 1 : 0);
  }

  public String label() {
    return completed + " completed · " + skipped + " skipped · "
        + (finished() ? unattempted() + " unattempted" + (attempts > 0 ? " · 1 failed" : "")
            : item() + "/" + total + " · " + current);
  }
}

package org.tubalabs.canai.board.ticket.prompts;

import java.util.Optional;
import lombok.Builder;

/** An editor exchange that can be published with a newly registered ticket. */
@Builder(toBuilder = true)
public record TicketPromptAttempt(TicketPromptRequestDbo request,
                                  Optional<TicketPromptResponseDbo> response) {
}

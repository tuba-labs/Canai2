package org.tubalabs.canai.board.prompts;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;

/** Current editor values, including references to attachments still in the browser. */
public record TicketRewriteInput(TicketDraft ticket, List<String> categories, List<String> goals,
                                 List<String> uploads, Set<UUID> retained) {
  public PromptInput.Draft prompt(TicketId id, List<String> savedFiles, boolean editing) {
    return new PromptInput.Draft(ticket.toBuilder().candidateId(Optional.of(id)).build(),
        categories, goals, Stream.concat(savedFiles.stream(), uploads.stream()).toList(), editing);
  }
}

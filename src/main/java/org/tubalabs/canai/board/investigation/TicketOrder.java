package org.tubalabs.canai.board.investigation;

import java.util.Optional;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptEngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

/** Explicit user choices belong to the request, independently of the conversation engine. */
public record TicketOrder(boolean automatic, int maximum, boolean ready, boolean skipDesign,
                          boolean aiTests, EngineChoice design, EngineChoice implementation) {
  public TicketOrder {
    TicketFields.ticketEngine(design);
    TicketFields.ticketEngine(implementation);
    if (automatic && maximum < 1) {
      throw new IllegalArgumentException("Set Maximum tickets to at least one.");
    }
  }

  Proposal apply(Proposal draft) {
    return new Proposal(draft.title(), draft.text(), PromptEngineChoice.from(design),
        PromptEngineChoice.from(implementation), draft.categories(), draft.proposedTestableGoals(),
        draft.attachmentIds(), draft.dependsOn());
  }

  BoardSettingsDbo apply(BoardSettingsDbo defaults) {
    return defaults.toBuilder().markReadyByDefault(ready).skipDesignByDefault(skipDesign)
        .aiTestsByDefault(aiTests).suggestedDesignEngine(Optional.of(design))
        .suggestedImplementationEngine(Optional.of(implementation)).build();
  }
}

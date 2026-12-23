package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptEngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

/** Explicit user choices belong to the request, independently of the conversation engine. */
@Builder(toBuilder = true)
public record TicketOrder(boolean automatic, int maximum, boolean ready, boolean skipDesign,
                          boolean aiTests, EngineChoice design, EngineChoice implementation,
                          UUID templateRevision, @JsonIgnore TicketTemplate template) {

  public TicketOrder(boolean automatic, int maximum, boolean ready, boolean skipDesign,
      boolean aiTests, EngineChoice design, EngineChoice implementation) {
    this(automatic, maximum, ready, skipDesign, aiTests, design, implementation, null, null);
  }

  public TicketOrder {
    TicketFields.ticketEngine(design);
    TicketFields.ticketEngine(implementation);
    if (automatic && maximum < 1) {
      throw new IllegalArgumentException("Set Maximum tickets to at least one.");
    }
  }

  public Proposal apply(Proposal draft) {
    final DraftRequirements requirements = new DraftRequirements(template, draft.templateValues());
    final TicketWork work = requirements.work(draft.work());
    final EngineChoice planner = work.type() == TicketType.MICRO_IMPLEMENTATION
        ? implementation : design;
    final String title = requirements.title(draft.title());
    final String text = work.type() == TicketType.SEQUENTIAL
        ? requirements.text(title, SubtaskList.parse(draft.text()))
        : requirements.text(title, draft.text());
    return draft.toBuilder().title(title).text(text)
        .designEngine(PromptEngineChoice.from(planner))
        .implementationEngine(PromptEngineChoice.from(implementation))
        .categories(requirements.categories(draft.categories()))
        .proposedTestableGoals(requirements.goals(draft.proposedTestableGoals()))
        .work(work).build();
  }

  BoardSettingsDbo apply(BoardSettingsDbo defaults) {
    return defaults.toBuilder().markReadyByDefault(ready).skipDesignByDefault(skipDesign)
        .aiTestsByDefault(aiTests).suggestedDesignEngine(Optional.of(design))
        .suggestedImplementationEngine(Optional.of(implementation)).build();
  }
}

package org.tubalabs.canai.board.prompts.context;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.investigation.BacklogPlan;
import org.tubalabs.canai.board.investigation.CreationBatch;
import org.tubalabs.canai.board.investigation.CreationLedger;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.PlanOperationDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;

/** Approved inputs and settled results for one independent execution turn. */
public record CreationContext(CreationStateDbo state, int maximum, Optional<BacklogPlan> plan,
                              List<CreationLedger.Entry> registered, List<PlanOperationDbo> edits) {
  public boolean creating() {
    return plan.map(value -> !value.scope().create().isEmpty()).orElse(true);
  }

  public boolean editing() {
    return plan.filter(value -> value.scope().edits()).isPresent();
  }

  public String instructions(PromptFragments fragments) throws IOException {
    final int remaining = maximum - state.registered() - edits.size();
    final String changes = editing() ? fragments.lines(PromptType.BATCH_EDITS) : "";
    final String creation = creating() ? fragments.lookup().get(PromptType.BATCH_CREATION)
        .render(Map.of("firstNumber", Integer.toString(state.registered() + 1),
            "batchSize", Integer.toString(Math.min(CreationBatch.SIZE, remaining)))).strip()
        + "\n" : "";
    return fragments.lines(PromptType.BATCH_EXECUTION) + "Remaining slots: " + remaining + ".\n"
        + changes + creation;
  }

  public String data() {
    final ObjectNode data = PromptYaml.NODES.objectNode();
    plan.ifPresent(value -> {
      data.putPOJO("approvedScope", value.scope());
      data.putPOJO("eligible", value.candidates());
    });
    data.putPOJO("priorEdits", edits.stream().map(PlanOperationDbo::change).toList());
    data.putPOJO("registered", registered);
    data.put("remaining", state.remaining());
    return PromptYaml.render("creation", data);
  }
}

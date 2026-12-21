package org.tubalabs.canai.http.investigation;

import java.util.Optional;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.TicketOrder;
import org.tubalabs.canai.http.EngineChoiceForm;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

record TicketOrderForm(EngineChoiceForm designEngine, EngineChoiceForm implementationEngine,
                       Boolean automatic, Integer maximum, Boolean ready, Boolean skipDesign,
                       Boolean aiTests) {
  static TicketOrderForm from(BoardSettingsDbo defaults) {
    return new TicketOrderForm(EngineChoiceForm.from(defaults.suggestedDesignEngine()),
        EngineChoiceForm.from(defaults.suggestedImplementationEngine()), false, 1000,
        defaults.markReadyByDefault(), defaults.skipDesignByDefault(), defaults.aiTestsByDefault());
  }

  Optional<TicketOrder> selection(HarnessRegistry registry, boolean single) {
    final boolean auto = Boolean.TRUE.equals(automatic);
    if (!auto && designEngine == null && implementationEngine == null) {
      return Optional.empty();
    }
    return Optional.of(new TicketOrder(auto, single ? 1 : maximum == null ? 0 : maximum,
        Boolean.TRUE.equals(ready), Boolean.TRUE.equals(skipDesign),
        Boolean.TRUE.equals(aiTests), engine(designEngine, registry),
        engine(implementationEngine, registry)));
  }

  private static EngineChoice engine(EngineChoiceForm form, HarnessRegistry registry) {
    if (form == null || registry.find(form.harness()).isEmpty()) {
      throw new IllegalArgumentException("Choose registered ticket engines.");
    }
    return form.toChoice(false).orElseThrow();
  }
}

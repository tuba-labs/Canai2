package org.tubalabs.canai.http.investigation;

import java.util.Optional;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.TicketOrder;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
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

  Optional<TicketOrder> selection(HarnessRegistry registry, TicketTemplate template,
      boolean single) {
    final boolean auto = Boolean.TRUE.equals(automatic);
    if (template == null && !auto && designEngine == null && implementationEngine == null) {
      return Optional.empty();
    }
    final Optional<TicketTemplateDbo> fields = Optional.ofNullable(template)
        .map(TicketTemplate::fields);
    final boolean yolo = fields.map(TicketTemplateDbo::ticketType).orElse(null) == TicketType.YOLO;
    final TicketOrder order = new TicketOrder(auto, single ? 1 : maximum == null ? 0 : maximum,
        !yolo && fields.map(TicketTemplateDbo::ready).orElse(Boolean.TRUE.equals(ready)),
        fields.map(TicketTemplateDbo::skipDesign).orElse(Boolean.TRUE.equals(skipDesign)),
        fields.map(TicketTemplateDbo::aiTests).orElse(Boolean.TRUE.equals(aiTests)),
        fields.map(TicketTemplateDbo::designEngine).orElseGet(() -> engine(designEngine, registry)),
        fields.map(TicketTemplateDbo::implementationEngine)
            .orElseGet(() -> engine(implementationEngine, registry)),
        fields.map(TicketTemplateDbo::revision).orElse(null), template);
    if (yolo && !"codex".equals(order.implementation().harness())) {
      throw new IllegalArgumentException("Choose Codex for YOLO execution.");
    }
    return Optional.of(order);
  }

  private static EngineChoice engine(EngineChoiceForm form, HarnessRegistry registry) {
    if (form == null || registry.find(form.harness()).isEmpty()) {
      throw new IllegalArgumentException("Choose registered ticket engines.");
    }
    return form.toChoice(false).orElseThrow();
  }
}

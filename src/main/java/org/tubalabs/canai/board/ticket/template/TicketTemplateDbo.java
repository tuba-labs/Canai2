package org.tubalabs.canai.board.ticket.template;

import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Null means inherit. A negative child count means the field was excluded. */
@Builder(toBuilder = true)
public record TicketTemplateDbo(UUID id, UUID revision, String name, TicketType ticketType,
                                String title, String description, int goals, int categories,
                                TicketPriority priority, String color, String branchSuffix,
                                EngineChoice designEngine, EngineChoice implementationEngine,
                                Boolean ready, Boolean skipDesign, Boolean aiTests,
                                Maintenance.Scope scope, String resource) {
  public TicketTemplateDbo {
    try {
      name = TicketFields.line(name.strip(), "template name", 100);
    } catch (final IllegalArgumentException invalid) {
      throw new InvalidTemplateField("templateName", invalid.getMessage(), invalid);
    }
    if (color != null && !color.isEmpty()) {
      try {
        CardColor.valueOf(color);
      } catch (final IllegalArgumentException invalid) {
        throw new InvalidTemplateField("color", "Choose an available color.", invalid);
      }
    }
    if (ticketType != null && !TicketWork.supported(ticketType)) {
      throw new InvalidTemplateField("ticketType", "Choose an available ticket type.");
    }
    if (ticketType == TicketType.YOLO && implementationEngine != null
        && !"codex".equals(implementationEngine.harness())) {
      throw new InvalidTemplateField("implementationEngine.harness",
          "Choose Codex for YOLO execution.");
    }
  }
}

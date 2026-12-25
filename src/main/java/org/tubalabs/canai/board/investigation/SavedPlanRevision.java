package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;
import org.tubalabs.canai.board.ticket.template.TemplateSnapshot;

/** The approval UUID covers the original record text, including type names in two fields. */
final class SavedPlanRevision {
  private SavedPlanRevision() {
  }

  static boolean matches(InvestigationFiles files, TurnDbo message, Path header,
      BacklogPlan plan, UUID expected) throws IOException {
    final List<String> create = new ArrayList<>();
    files.read(header, JsonNode.class).at("/scope/create")
        .forEach(item -> create.add(item.textValue()));
    final String scope = plan.scope().toString();
    final String order = plan.order().toString();
    String originalScope = scope;
    String originalOrder = order;
    if (create.contains(StoredTicketTypes.RETIRED)) {
      final PlanScope current = plan.scope();
      originalScope = "PlanScope[objective=" + current.objective() + ", consequences="
          + current.consequences() + ", maximum=" + current.maximum() + ", create=" + create
          + ", targets=" + current.targets() + ", priorities=" + current.priorities()
          + ", categories=" + current.categories() + ", dependencies=" + current.dependencies()
          + "]";
    }
    if (plan.order().template() != null) {
      final Path template = new TemplateSnapshot(files,
          files.turn(message).resolve("template")).header();
      if (StoredTicketTypes.RETIRED.equals(files.read(template, JsonNode.class)
          .path("ticketType").asText())) {
        final String name = plan.order().template().fields().name();
        final int offset = order.indexOf(", ticketType=IMPLEMENTATION, title=",
            order.indexOf(", name=") + ", name=".length() + name.length());
        originalOrder = order.substring(0, offset) + ", ticketType=" + StoredTicketTypes.RETIRED
            + order.substring(offset + ", ticketType=IMPLEMENTATION".length());
      }
    }
    final String value = "BacklogPlan[exchange=" + plan.exchange() + ", investigation="
        + plan.investigation() + ", turn=" + plan.turn() + ", board=" + plan.board()
        + ", scope=" + originalScope + ", order=" + originalOrder + ", candidates="
        + plan.candidates() + ", assignments=" + plan.assignments() + "]";
    if (scope.equals(originalScope) && order.equals(originalOrder)) {
      return expected.equals(plan.revision());
    }
    return expected.equals(UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)));
  }
}

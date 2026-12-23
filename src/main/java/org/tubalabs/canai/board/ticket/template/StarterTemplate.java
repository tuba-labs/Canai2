package org.tubalabs.canai.board.ticket.template;

import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketType;

@Getter
@RequiredArgsConstructor
public enum StarterTemplate {
  USE_CASE("Use case", "Let ${user} ${action}",
      "As ${user}, I want to ${action} so that ${benefit}.",
      "${user} can ${action} and see ${result}."),
  BUG_REPORT("Bug report", "Fix ${problem}",
      "Steps to reproduce\n${steps}\n\nObserved\n${problem}\n\nExpected\n${expected}",
      "Following the reproduction steps gives ${expected}."),
  UI_CHANGE("UI change", "Update the view at ${url}",
      "In view at ${url}, ${change}.",
      "The view at ${url} shows the requested change."),
  RESTORE_BEHAVIOR("Restore behavior", "Restore ${behavior}",
      "Previously, ${behavior}. Now, ${regression}. Restore the previous behavior.",
      "After ${steps}, the original behavior is restored: ${behavior}."),
  TEST_FEATURE("Test feature", "Test ${feature}",
      "Check ${feature} at ${url}.\n\nSteps\n${steps}\n\nExpected\n${expected}",
      "At ${url}, ${feature} produces ${expected}.");

  private final String label;
  private final String title;
  private final String description;
  private final String goal;

  public TicketTemplate create() {
    final TicketTemplateDbo fields = TicketTemplateDbo.builder()
        .id(UUID.randomUUID()).revision(UUID.randomUUID()).name(label)
        .ticketType(this == TEST_FEATURE ? TicketType.TEST_FEATURE : TicketType.IMPLEMENTATION)
        .title(title).description(description).goals(1).categories(-1).build();
    return new TicketTemplate(fields, List.of(goal), List.of());
  }
}

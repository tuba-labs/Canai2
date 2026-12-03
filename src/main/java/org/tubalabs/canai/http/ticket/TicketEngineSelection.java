package org.tubalabs.canai.http.ticket;

import java.util.Optional;
import org.springframework.validation.BindingResult;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.http.EngineChoiceForm;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

/** Holds submitted values so validation can redisplay the entire ticket draft. */
record TicketEngineSelection(String harness, String model, String effort) {
  static final TicketEngineSelection EMPTY = new TicketEngineSelection(null, null, null);

  static TicketEngineSelection from(EngineChoice choice) {
    return new TicketEngineSelection(choice.harness(),
        choice.mode() == null ? null : choice.mode().modelName(),
        choice.effort() == null ? null : choice.effort().name());
  }

  Optional<EngineChoice> choice(String field, HarnessRegistry harnesses, BindingResult binding) {
    final AIEffort selectedEffort;
    try {
      selectedEffort = effort == null || effort.isEmpty() ? null : AIEffort.valueOf(effort);
    } catch (final IllegalArgumentException e) {
      binding.rejectValue(field + ".effort", "invalid");
      return Optional.empty();
    }
    final EngineChoice choice;
    try {
      choice = new EngineChoiceForm(true, harness, model, selectedEffort)
          .toChoice(false).orElseThrow();
    } catch (final IllegalArgumentException e) {
      binding.rejectValue(field + ".harness", "invalid");
      return Optional.empty();
    }
    if (harnesses.find(choice.harness()).isEmpty()) {
      binding.rejectValue(field + ".harness", "unknown");
      return Optional.empty();
    }
    try {
      TicketFields.ticketEngine(choice);
      return Optional.of(choice);
    } catch (final IllegalArgumentException e) {
      binding.rejectValue(field + ".model", "invalid");
      return Optional.empty();
    }
  }
}

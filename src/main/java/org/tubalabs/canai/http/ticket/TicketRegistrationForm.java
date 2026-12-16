package org.tubalabs.canai.http.ticket;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.validation.BindingResult;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

record TicketRegistrationForm(
    String title,
    String description,
    String branchSuffix,
    String priority,
    String ready,
    String skipDesign,
    TicketEngineSelection designEngine,
    TicketEngineSelection implementationEngine,
    List<String> categoryIds,
    UUID rewriteKey) {

  TicketRegistrationForm {
    title = Objects.toString(title, "");
    description = Objects.toString(description, "");
    branchSuffix = Objects.toString(branchSuffix, "");
    designEngine = Objects.requireNonNullElse(designEngine, TicketEngineSelection.EMPTY);
    implementationEngine = Objects.requireNonNullElse(implementationEngine,
        TicketEngineSelection.EMPTY);
    categoryIds = categoryIds == null ? List.of() : categoryIds.stream()
        .filter(Objects::nonNull).distinct().toList();
    rewriteKey = rewriteKey == null ? UUID.randomUUID() : rewriteKey;
  }

  static TicketRegistrationForm empty(Optional<EngineChoice> defaultDesign,
      Optional<EngineChoice> defaultImplementation) {
    return new TicketRegistrationForm("", "", "", TicketPriority.MEDIUM.name(), null, null,
        defaultDesign.map(TicketEngineSelection::from).orElse(TicketEngineSelection.EMPTY),
        defaultImplementation.map(TicketEngineSelection::from).orElse(TicketEngineSelection.EMPTY),
        List.of(), null);
  }

  static TicketRegistrationForm from(TicketDbo ticket, List<String> categoryIds) {
    return new TicketRegistrationForm(ticket.title(), ticket.text(),
        TicketBranchName.suffix(ticket), ticket.priority().name(), Boolean.toString(ticket.ready()),
        Boolean.toString(ticket.skipDesign()),
        TicketEngineSelection.from(ticket.suggestedDesignEngine()),
        TicketEngineSelection.from(ticket.suggestedImplementationEngine()), categoryIds, null);
  }

  static TicketRegistrationForm mergeCleanup(TicketDbo ticket, Optional<EngineChoice> design,
      Optional<EngineChoice> implementation) {
    final String branch = ticket.branchName().isEmpty() ? "" : "\nReview branch `"
        + ticket.branchName() + "`.\n";
    final String text = """
        Review the repository state left by ticket `%s` after an invalid AI reply in Merging.
        %s
        Inspect the merge state, branch and worktree. Identify any cleanup still needed,
        preserve unrelated changes, and verify the repository state afterward.
        """.formatted(ticket.id().value(), branch);
    return new TicketRegistrationForm("Check merge cleanup for " + ticket.id().value(), text, "",
        TicketPriority.EMERGENCY.name(), null, null,
        design.map(TicketEngineSelection::from).orElse(TicketEngineSelection.EMPTY),
        implementation.map(TicketEngineSelection::from).orElse(TicketEngineSelection.EMPTY),
        List.of(), null);
  }

  Optional<TicketDraft> draft(BindingResult binding, HarnessRegistry harnesses,
      Optional<EngineChoice> defaultDesign, Optional<EngineChoice> defaultImplementation,
      String savedBranchSuffix, boolean allowMissingTitle) {
    if (!title.isBlank() || !allowMissingTitle) {
      try {
        TicketFields.title(title);
      } catch (final IllegalArgumentException e) {
        binding.rejectValue("title", "invalid");
      }
    }
    if (!branchSuffix.equals(savedBranchSuffix) && !TicketBranchName.validInput(branchSuffix)) {
      binding.rejectValue("branchSuffix", "invalid");
    }
    final Optional<TicketPriority> selected = Arrays.stream(TicketPriority.values())
        .filter(candidate -> candidate.name().equals(priority)).findFirst();
    if (selected.isEmpty()) {
      binding.rejectValue("priority", "invalid");
    }
    if (ready != null && !"true".equals(ready) && !"false".equals(ready)) {
      binding.rejectValue("ready", "invalid");
    }
    if (skipDesign != null && !"true".equals(skipDesign) && !"false".equals(skipDesign)) {
      binding.rejectValue("skipDesign", "invalid");
    }
    final Optional<EngineChoice> design = withDefault(designEngine, defaultDesign)
        .choice("designEngine", harnesses, binding);
    final Optional<EngineChoice> implementation = withDefault(implementationEngine,
        defaultImplementation).choice("implementationEngine", harnesses, binding);
    return binding.hasErrors() ? Optional.empty() : Optional.of(TicketDraft.builder()
        .title(title).text(description).priority(selected.orElseThrow()).branchSuffix(branchSuffix)
        .ready("true".equals(ready)).skipDesign("true".equals(skipDesign))
        .designEngine(design.orElseThrow()).implementationEngine(implementation.orElseThrow())
        .build());
  }

  private static TicketEngineSelection withDefault(TicketEngineSelection selection,
      Optional<EngineChoice> defaults) {
    return TicketEngineSelection.EMPTY.equals(selection)
        ? defaults.map(TicketEngineSelection::from).orElse(selection) : selection;
  }
}

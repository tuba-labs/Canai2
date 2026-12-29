package org.tubalabs.canai.http.ticket;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.springframework.validation.BindingResult;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.recovery.RecoveryDraft;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.tools.MetadataText;

@Builder(toBuilder = true)
record TicketRegistrationForm(
    String title,
    String description,
    String branchSuffix,
    String priority,
    String color,
    String ready,
    String skipDesign,
    String aiTests,
    TicketEngineSelection designEngine,
    TicketEngineSelection implementationEngine,
    List<String> categoryIds,
    List<String> dependsOn,
    List<String> see,
    UUID rewriteKey,
    String ticketType,
    String scope,
    String resource,
    String subtasks) {

  TicketRegistrationForm {
    subtasks = Objects.toString(subtasks, "");
    ticketType = Objects.toString(ticketType, "IMPLEMENTATION");
    color = Objects.toString(color, "");
    title = Objects.toString(title, "");
    description = Objects.toString(description, "");
    branchSuffix = Objects.toString(branchSuffix, "");
    designEngine = Objects.requireNonNullElse(designEngine, TicketEngineSelection.EMPTY);
    implementationEngine = Objects.requireNonNullElse(implementationEngine,
        TicketEngineSelection.EMPTY);
    categoryIds = categoryIds == null ? List.of() : categoryIds.stream()
        .filter(Objects::nonNull).distinct().toList();
    dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
    see = see == null ? List.of() : see.stream().distinct().toList();
    rewriteKey = rewriteKey == null ? UUID.randomUUID() : rewriteKey;
  }

  static TicketRegistrationForm empty(Choices choices) {
    return newTicket("", TicketType.IMPLEMENTATION.name(),
        choices.defaults().orElseGet(() -> BoardSettingsDbo.builder().build()));
  }

  static TicketRegistrationForm quick(String text, String type, BoardSettingsDbo defaults) {
    final TicketRegistrationForm form = newTicket(text, type, defaults);
    // Leave invalid lines intact so title validation also catches errors past the cutoff.
    if (text.codePointCount(0, text.length()) <= TicketFields.QUICK_TITLE_LENGTH
        || !MetadataText.singleLine(text)) {
      return form;
    }
    final int end = text.offsetByCodePoints(0, TicketFields.QUICK_TITLE_LENGTH);
    return form.toBuilder().title(text.substring(0, end)).description(text).build();
  }

  private static TicketRegistrationForm newTicket(String title, String type,
      BoardSettingsDbo defaults) {
    return new TicketRegistrationForm(title, "", "", TicketPriority.MEDIUM.name(), "",
        Boolean.toString(defaults.markReadyByDefault()),
        Boolean.toString(defaults.skipDesignByDefault()),
        defaults.aiTestsByDefault().toString(),
        defaults.suggestedDesignEngine().map(TicketEngineSelection::from)
            .orElse(TicketEngineSelection.EMPTY),
        defaults.suggestedImplementationEngine().map(TicketEngineSelection::from)
            .orElse(TicketEngineSelection.EMPTY),
        List.of(), List.of(), List.of(), null, type, Maintenance.Scope.READ_ONLY.name(), "", "");
  }

  static TicketRegistrationForm from(TicketDbo ticket, List<String> categoryIds,
      List<TicketId> dependencies, String subtasks) {
    return new TicketRegistrationForm(ticket.title(), ticket.text(),
        TicketBranchName.suffix(ticket), ticket.priority().name(),
        ticket.color().map(Enum::name).orElse(""), Boolean.toString(ticket.ready()),
        Boolean.toString(ticket.skipDesign()), Boolean.toString(ticket.aiTests()),
        TicketEngineSelection.from(ticket.suggestedDesignEngine()),
        TicketEngineSelection.from(ticket.suggestedImplementationEngine()), categoryIds,
        dependencies.stream().map(TicketId::value).toList(), List.of(), null, ticket.type().name(),
        ticket.maintenance().map(value -> value.scope().name()).orElse(null),
        ticket.maintenance().map(Maintenance::resource).orElse(null), subtasks);
  }

  static TicketRegistrationForm installCodebase(Choices choices, boolean yolo) {
    final TicketRegistrationForm defaults = empty(choices);
    return new TicketRegistrationForm("Install Codebase Memory",
        "Install codebase-memory-mcp 0.13.0 with CBM Lens for the Canai server account. "
            + "Use the official DeusData/codebase-memory-mcp release, verify its checksum "
            + "and executable version. Leave agent settings and indexing unchanged."
            + (yolo ? " Place the executable in ~/.local/bin." : ""),
        "", TicketPriority.MEDIUM.name(), "", "false", "false", defaults.aiTests(),
        defaults.designEngine(), defaults.implementationEngine(),
        List.of(), List.of(), List.of(), null,
        yolo ? "YOLO" : "MAINTENANCE", yolo ? null : "CODEBASE_MEMORY", "", "");
  }

  static TicketRegistrationForm recovery(RecoveryDraft draft, Choices choices) {
    final TicketRegistrationForm defaults = empty(choices);
    return new TicketRegistrationForm(draft.title(), draft.description(), "",
        TicketPriority.MEDIUM.name(), "", "false", "false", defaults.aiTests(),
        defaults.designEngine(),
        defaults.implementationEngine(), List.of(), List.of(), List.of(), null, draft.type().name(),
        Maintenance.Scope.READ_ONLY.name(), "", "");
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
    final Optional<Maintenance> maintenance = maintenance(binding);
    final boolean sequential = "SEQUENTIAL".equals(ticketType);
    if (sequential && description.isBlank()) {
      binding.rejectValue("description", "required");
    }
    if (sequential && subtasks.isBlank()) {
      binding.rejectValue("subtasks", "required");
    }
    final boolean yolo = "YOLO".equals(ticketType);
    if (!yolo && !"TEST_FEATURE".equals(ticketType) && maintenance.isEmpty()
        && !branchSuffix.equals(savedBranchSuffix)
        && !TicketBranchName.validInput(branchSuffix)) {
      binding.rejectValue("branchSuffix", "invalid");
    }
    final Optional<TicketPriority> selected = Arrays.stream(TicketPriority.values())
        .filter(candidate -> candidate.name().equals(priority)).findFirst();
    if (selected.isEmpty()) {
      binding.rejectValue("priority", "invalid");
    }
    final Optional<CardColor> chosen = Arrays.stream(CardColor.values())
        .filter(candidate -> candidate.name().equals(color)).findFirst();
    if (!color.isEmpty() && chosen.isEmpty()) {
      binding.rejectValue("color", "invalid");
    }
    final boolean markReady = checked(ready, "ready", binding);
    final boolean skip = checked(skipDesign, "skipDesign", binding);
    final boolean tests = checked(aiTests, "aiTests", binding);
    final Optional<EngineChoice> implementation = withDefault(implementationEngine,
        defaultImplementation).choice("implementationEngine", harnesses, binding);
    final Optional<EngineChoice> design = withDefault(designEngine, defaultDesign)
        .choice("designEngine", harnesses, binding);
    if (yolo && implementation.filter(engine -> !"codex".equals(engine.harness())).isPresent()) {
      binding.rejectValue("implementationEngine.harness", "codex");
    }
    return binding.hasErrors() ? Optional.empty() : Optional.of(TicketDraft.builder()
        .type(TicketType.valueOf(ticketType))
        .title(title)
        .text(sequential ? new SubtaskList(description, subtasks).draft() : description)
        .priority(selected.orElseThrow()).color(chosen)
        .maintenance(maintenance).branchSuffix(maintenance.isPresent() ? "" : branchSuffix)
        .ready(markReady).skipDesign(maintenance.isEmpty() && skip).aiTests(tests)
        .designEngine(design.orElseThrow())
        .implementationEngine(implementation.orElseThrow()).build());
  }

  private Optional<Maintenance> maintenance(BindingResult binding) {
    if ("SEQUENTIAL".equals(ticketType)
        || "IMPLEMENTATION".equals(ticketType)
        || "TEST_FEATURE".equals(ticketType) || "YOLO".equals(ticketType)) {
      return Optional.empty();
    }
    if ("MAINTENANCE".equals(ticketType)) {
      final Maintenance.Scope access;
      try {
        access = Maintenance.Scope.valueOf(Objects.toString(scope, ""));
      } catch (final IllegalArgumentException invalid) {
        binding.rejectValue("scope", "invalid");
        return Optional.empty();
      }
      try {
        return Optional.of(new Maintenance(access, resource));
      } catch (final IllegalArgumentException invalid) {
        binding.rejectValue(access == Maintenance.Scope.REPOSITORY
            || access == Maintenance.Scope.LOCAL_FILESYSTEM ? "resource" : "scope", "invalid");
        return Optional.empty();
      }
    }
    binding.rejectValue("ticketType", "invalid");
    return Optional.empty();
  }

  private static boolean checked(String value, String field, BindingResult binding) {
    if (value != null && !"true".equals(value) && !"false".equals(value)) {
      binding.rejectValue(field, "invalid");
    }
    return "true".equals(value);
  }

  private static TicketEngineSelection withDefault(TicketEngineSelection selection,
      Optional<EngineChoice> defaults) {
    return TicketEngineSelection.EMPTY.equals(selection)
        ? defaults.map(TicketEngineSelection::from).orElse(selection) : selection;
  }
}

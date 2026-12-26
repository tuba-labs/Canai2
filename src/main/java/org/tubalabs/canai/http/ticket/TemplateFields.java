package org.tubalabs.canai.http.ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.validation.BindingResult;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.template.InvalidTemplateField;
import org.tubalabs.canai.board.ticket.template.TemplateText;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.http.ticket.TicketRegistrationPage.Choices;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

record TemplateFields(List<String> included) {
  static TemplateFields from(TicketTemplateDbo fields) {
    final List<String> selected = new ArrayList<>();
    if (fields.ticketType() != null) {
      selected.add("ticketType");
    }
    if (fields.goals() >= 0) {
      selected.add("goals");
    }
    if (fields.categories() >= 0) {
      selected.add("categoryIds");
    }
    if (fields.title() != null) {
      selected.add("title");
    }
    if (fields.description() != null) {
      selected.add("description");
    }
    if (fields.priority() != null) {
      selected.add("priority");
    }
    if (fields.color() != null) {
      selected.add("color");
    }
    if (fields.branchSuffix() != null) {
      selected.add("branchSuffix");
    }
    if (fields.designEngine() != null) {
      selected.add("designEngine");
    }
    if (fields.implementationEngine() != null) {
      selected.add("implementationEngine");
    }
    if (fields.ready() != null) {
      selected.add("ready");
    }
    if (fields.skipDesign() != null) {
      selected.add("skipDesign");
    }
    if (fields.aiTests() != null) {
      selected.add("aiTests");
    }
    if (fields.scope() != null) {
      selected.add("scope");
    }
    if (fields.resource() != null) {
      selected.add("resource");
    }
    return new TemplateFields(selected);
  }

  TicketTemplate read(UUID id, String name, TicketRegistrationForm form, List<String> goals,
      Choices choices, HarnessRegistry registry, BindingResult binding) {
    final String title = value("title", form.title());
    if (title != null && !title.isBlank()) {
      try {
        TicketFields.title(title);
      } catch (final IllegalArgumentException invalid) {
        throw new InvalidTemplateField("title", invalid.getMessage(), invalid);
      }
    }
    if (included.contains("branchSuffix") && !TicketBranchName.validInput(form.branchSuffix())) {
      throw new InvalidTemplateField("branchSuffix", "Check the branch suffix.");
    }
    final List<String> categories = included.contains("categoryIds")
        ? choices.aliases().selection(form.categoryIds()) : List.of();
    if (!choices.categories().orElse(List.of()).containsAll(categories)) {
      throw new InvalidTemplateField("categoryIds", "Choose available categories.");
    }
    final TicketTemplateDbo fields = new TicketTemplateDbo(id, UUID.randomUUID(), name,
        choice("ticketType", TicketType.class, form.ticketType()),
        title, value("description", form.description()), included.contains("goals") ? goals.size() : -1,
        included.contains("categoryIds") ? categories.size() : -1,
        choice("priority", TicketPriority.class, form.priority()),
        value("color", form.color()), value("branchSuffix", form.branchSuffix()),
        engine("designEngine", form.designEngine(), registry, binding),
        engine("implementationEngine", form.implementationEngine(), registry, binding),
        flag("ready", form.ready()), flag("skipDesign", form.skipDesign()),
        flag("aiTests", form.aiTests()),
        choice("scope", Maintenance.Scope.class, form.scope()), value("resource", form.resource()));
    if (fields.scope() != null && fields.resource() != null) {
      try {
        new Maintenance(fields.scope(), fields.resource());
      } catch (final IllegalArgumentException invalid) {
        throw new InvalidTemplateField("resource", invalid.getMessage(), invalid);
      }
    }
    return new TicketTemplate(fields, included.contains("goals") ? goals : List.of(), categories);
  }

  private <E extends Enum<E>> E choice(String key, Class<E> type, String value) {
    if (!included.contains(key)) {
      return null;
    }
    try {
      return Enum.valueOf(type, Objects.toString(value, ""));
    } catch (final IllegalArgumentException invalid) {
      throw new InvalidTemplateField(key, "Choose one of the available options.", invalid);
    }
  }

  private String value(String key, String value) {
    return included.contains(key) ? Objects.toString(value, "") : null;
  }

  private Boolean flag(String key, String value) {
    if (!included.contains(key)) {
      return null;
    }
    if (!"true".equals(value) && !"false".equals(value)) {
      throw new InvalidTemplateField(key, "Choose On or Off for each included option.");
    }
    return Boolean.valueOf(value);
  }

  private EngineChoice engine(String key, TicketEngineSelection value, HarnessRegistry registry,
      BindingResult binding) {
    return included.contains(key) ? value.choice(key, registry, binding)
        .orElseThrow(() -> new IllegalArgumentException("Choose a valid engine.")) : null;
  }

  static TicketRegistrationForm apply(TicketTemplate template, TemplateText text, Choices choices) {
    final TicketRegistrationForm base = TicketRegistrationForm.empty(choices);
    final TicketTemplateDbo fields = template.fields();
    return new TicketRegistrationForm(text.title(), text.description(), fields.branchSuffix(),
        Objects.toString(fields.priority(), base.priority()), fields.color(),
        Objects.toString(fields.ready(), base.ready()),
        Objects.toString(fields.skipDesign(), base.skipDesign()),
        Objects.toString(fields.aiTests(), base.aiTests()),
        Optional.ofNullable(fields.designEngine()).map(TicketEngineSelection::from)
            .orElse(base.designEngine()),
        Optional.ofNullable(fields.implementationEngine()).map(TicketEngineSelection::from)
            .orElse(base.implementationEngine()),
        choices.aliases().selection(template.categories()), List.of(), List.of(), null,
        Objects.toString(fields.ticketType(), base.ticketType()),
        Objects.toString(fields.scope(), "READ_ONLY"), fields.resource(), "");
  }
}

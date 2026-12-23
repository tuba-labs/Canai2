package org.tubalabs.canai.board.investigation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.board.ticket.template.TemplateText;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;

/** Enforce the saved minimum even when a model omits it or a batch is replayed. */
public final class DraftRequirements {
  private final TicketTemplate template;
  private final Map<String, String> values = new LinkedHashMap<>();
  private final TemplateText required;

  public DraftRequirements(TicketTemplate template, Map<String, String> supplied) {
    this.template = template;
    if (template == null) {
      required = null;
      return;
    }
    final TemplateText patterns = TemplateText.from(template);
    for (final String name : patterns.names()) {
      values.put(name, supplied.getOrDefault(name, ""));
    }
    required = patterns.fill(values);
  }

  public String title(String title) {
    return values.isEmpty() ? title : TemplateText.substitute(title, values);
  }

  TicketWork work(TicketWork proposed) {
    if (template == null) {
      return proposed;
    }
    final TicketTemplateDbo fields = template.fields();
    final TicketType type = Objects.requireNonNullElse(fields.ticketType(), proposed.type());
    if (type != TicketType.MAINTENANCE) {
      return new TicketWork(type, "", "");
    }
    final String scope = Objects.toString(fields.scope(),
        proposed.scope().isEmpty() ? "READ_ONLY" : proposed.scope());
    final String resource = Objects.toString(fields.resource(),
        scope.equals(proposed.scope()) ? proposed.resource() : "");
    return new TicketWork(type, scope, resource);
  }

  public String text(String title, SubtaskList subtasks) {
    final String instructions = text(title, subtasks.instructions());
    return new SubtaskList(instructions, subtasks.names()).draft();
  }

  public String text(String title, String proposed) {
    if (template == null) {
      return proposed;
    }
    final String text = TemplateText.substitute(proposed, values);
    final List<String> missing = new ArrayList<>();
    final String heading = required.title();
    if (heading != null && !heading.isBlank() && !title.contains(heading)
        && !text.contains(heading)) {
      missing.add(heading);
    }
    final String description = required.description();
    if (description != null && !description.isBlank() && !text.contains(description)) {
      missing.add(description);
    }
    return missing.isEmpty() ? text
        : text + "\n\n## Template requirements\n\n" + String.join("\n\n", missing);
  }

  public List<String> goals(List<String> suggested) {
    if (template == null) {
      return suggested;
    }
    return Stream.concat(required.goals().stream(), suggested.stream()
        .map(goal -> TemplateText.substitute(goal, values)))
        .filter(goal -> !goal.isBlank()).distinct().toList();
  }

  List<String> categories(List<String> suggested) {
    if (template == null) {
      return suggested;
    }
    final Map<String, String> unique = new LinkedHashMap<>();
    Stream.concat(template.categories().stream(), suggested.stream()).forEach(name ->
        unique.putIfAbsent(MemoryCategoryName.key(name), name));
    return List.copyOf(unique.values());
  }
}

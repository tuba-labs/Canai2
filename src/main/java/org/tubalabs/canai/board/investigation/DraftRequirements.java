package org.tubalabs.canai.board.investigation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;

/** Enforce the saved minimum even when a model omits it or a batch is replayed. */
public record DraftRequirements(TicketTemplate template, Map<String, String> values) {
  private static final Pattern SLOT = Pattern.compile("\\$\\{([^{}\\s:]+)}",
      Pattern.UNICODE_CHARACTER_CLASS);

  public DraftRequirements(TicketTemplate template) {
    this(template, Map.of());
  }

  public String fill(String pattern) {
    if (template == null || pattern == null) {
      return pattern;
    }
    return SLOT.matcher(pattern).replaceAll(match ->
        Matcher.quoteReplacement(values.getOrDefault(match.group(1), "")));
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

  public String text(String title, String text) {
    if (template == null) {
      return text;
    }
    final List<String> missing = new ArrayList<>();
    final String heading = fill(template.fields().title());
    if (heading != null && !heading.isBlank() && !title.contains(heading)
        && !text.contains(heading)) {
      missing.add(heading);
    }
    final String description = fill(template.fields().description());
    if (description != null && !description.isBlank() && !text.contains(description)) {
      missing.add(description);
    }
    return missing.isEmpty() ? text
        : text + "\n\n## Template requirements\n\n" + String.join("\n\n", missing);
  }

  public List<String> goals(List<String> suggested) {
    return template == null ? suggested
        : Stream.concat(template.goals().stream(), suggested.stream()).map(this::fill)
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

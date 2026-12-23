package org.tubalabs.canai.board.ticket.template;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Only the included draft text participates in substitution. */
public record TemplateText(String title, String description, List<String> goals) {
  private static final Pattern NAME = Pattern.compile("\\$\\{([\\p{L}\\p{N}_.-]+)}");

  public static TemplateText from(TicketTemplate template) {
    return new TemplateText(template.fields().title(), template.fields().description(),
        template.goals());
  }

  public List<String> names() {
    return Stream.concat(Stream.of(title, description), goals.stream())
        .filter(Objects::nonNull).flatMap(value -> NAME.matcher(value).results())
        .map(match -> match.group(1)).distinct().toList();
  }

  public TemplateText fill(Map<String, String> values) {
    return new TemplateText(fill(title, values), fill(description, values),
        goals.stream().map(goal -> fill(goal, values)).toList());
  }

  public static String substitute(String text, Map<String, String> values) {
    return NAME.matcher(text).replaceAll(match ->
        Matcher.quoteReplacement(values.getOrDefault(match.group(1), match.group())));
  }

  private static String fill(String pattern, Map<String, String> values) {
    return pattern == null ? null : NAME.matcher(pattern).replaceAll(match ->
        Matcher.quoteReplacement(values.getOrDefault(match.group(1), "")));
  }
}

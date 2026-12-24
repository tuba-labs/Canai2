package org.tubalabs.canai.board;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Objects;
import lombok.Builder;

/** Per-board intervals in seconds. Problems default to five minutes, other caches to one hour. */
@JsonIgnoreProperties({"active", "archive", "dependencies", "hooks", "overview", "mcp", "stale"})
@Builder(toBuilder = true)
public record CacheLifetimesDbo(
    Integer tickets, Integer knowledge, Integer lessons, Integer skills, Integer reviews,
    Integer investigations, Integer backgroundStatus, Integer problems,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) Boolean manualProblems) {
  public static final CacheLifetimesDbo DEFAULTS = builder().build();

  public CacheLifetimesDbo {
    tickets = Objects.requireNonNullElse(tickets, 3600);
    knowledge = Objects.requireNonNullElse(knowledge, 3600);
    lessons = Objects.requireNonNullElse(lessons, 3600);
    skills = Objects.requireNonNullElse(skills, 3600);
    reviews = Objects.requireNonNullElse(reviews, 3600);
    investigations = Objects.requireNonNullElse(investigations, 3600);
    backgroundStatus = Objects.requireNonNullElse(backgroundStatus, 3600);
    problems = Objects.requireNonNullElse(problems, 300);
    manualProblems = Objects.requireNonNullElse(manualProblems, false);
  }

  public void validate() {
    if (tickets < 1 || knowledge < 1 || lessons < 1 || skills < 1 || reviews < 1
        || investigations < 1 || backgroundStatus < 1 || problems < 1) {
      throw new IllegalArgumentException("Cache intervals must be at least one second.");
    }
  }
}

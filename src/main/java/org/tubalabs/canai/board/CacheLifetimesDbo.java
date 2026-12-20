package org.tubalabs.canai.board;

import java.util.Objects;
import lombok.Builder;

/** Per-board intervals in seconds. Missing fields inherit the historical refresh intervals. */
@Builder(toBuilder = true)
public record CacheLifetimesDbo(
    Integer tickets, Integer knowledge, Integer lessons, Integer reviews,
    Integer active, Integer archive, Integer dependencies, Integer hooks,
    Integer investigations, Integer overview, Integer mcp, Integer stale) {
  public static final CacheLifetimesDbo DEFAULTS = builder().build();

  public CacheLifetimesDbo {
    tickets = Objects.requireNonNullElse(tickets, 3600);
    knowledge = Objects.requireNonNullElse(knowledge, 3600);
    lessons = Objects.requireNonNullElse(lessons, 3600);
    reviews = Objects.requireNonNullElse(reviews, 3600);
    active = Objects.requireNonNullElse(active, 5);
    archive = Objects.requireNonNullElse(archive, 300);
    dependencies = Objects.requireNonNullElse(dependencies, 15);
    hooks = Objects.requireNonNullElse(hooks, 5);
    investigations = Objects.requireNonNullElse(investigations, 3600);
    overview = Objects.requireNonNullElse(overview, 5);
    mcp = Objects.requireNonNullElse(mcp, 300);
    stale = Objects.requireNonNullElse(stale, 30);
  }

  public void validate() {
    if (tickets < 1 || knowledge < 1 || lessons < 1 || reviews < 1 || active < 1 || archive < 1
        || dependencies < 1 || hooks < 1 || investigations < 1 || overview < 1 || mcp < 1
        || stale < 1) {
      throw new IllegalArgumentException("Cache intervals must be at least one second.");
    }
  }
}

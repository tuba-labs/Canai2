package org.tubalabs.canai.app.dream;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.board.InvalidSetting;

public record DreamRequest(Set<DreamAssignment> jobs, Set<String> categories, Range range,
                           Optional<LocalDate> date) {
  public enum Range {
    ALL, CHANGES, DATE
  }

  public DreamRequest {
    jobs = Set.copyOf(jobs);
    categories = Set.copyOf(categories);
    if (jobs.isEmpty()) {
      throw new InvalidSetting("jobs", "Choose at least one job.");
    }
    if (range != Range.DATE) {
      date = Optional.empty();
    } else if (date.isEmpty() || date.get().isAfter(LocalDate.now())) {
      throw new InvalidSetting("since", "Choose today or an earlier date.");
    }
  }
}

package org.tubalabs.canai.board.knowledge.usage;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.knowledge.usage.ObservationDbo.Result;

public record VersionStatistics(EntryVersionDbo text, Optional<Integer> generality,
                                List<ObservationDbo> history) {
  private long count(Result result) {
    return history.stream().filter(item -> item.result() == result).count();
  }

  public long supplied() {
    return history.size() - discovered();
  }

  public long reports() {
    return supplied() - count(Result.UNKNOWN);
  }

  public long used() {
    return count(Result.USED);
  }

  public long discovered() {
    return count(Result.DISCOVERED);
  }

  public long tickets() {
    return history.stream().map(ObservationDbo::ticket).distinct().count();
  }

  public Optional<OffsetDateTime> lastUse() {
    return history.stream().filter(item -> item.result() == Result.USED
        || item.result() == Result.DISCOVERED).flatMap(item -> item.completed().stream())
        .max(OffsetDateTime::compareTo);
  }

  public Optional<Long> percentage() {
    final long denominator = reports();
    return denominator == 0 ? Optional.empty()
        : Optional.of(Math.round(100.0 * used() / denominator));
  }
}

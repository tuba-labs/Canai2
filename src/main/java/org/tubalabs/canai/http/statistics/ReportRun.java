package org.tubalabs.canai.http.statistics;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.http.TokenBreakdown;
import org.tubalabs.canai.http.ticket.TimingBreakdown;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenUsage;

public record ReportRun(String stage, OffsetDateTime started, Optional<TokenUsage> tokens,
                        Optional<TokenCharges> usd, boolean retrospective,
                        Optional<RunTiming> measurement, Optional<OffsetDateTime> completed)
    implements TicketUsage.Run {
  public TokenBreakdown usage() {
    return TokenBreakdown.from(TicketUsage.summarize(List.of(this)));
  }

  public Optional<TimingBreakdown> timing() {
    return measurement.map(TimingBreakdown::of);
  }

  public long elapsed() {
    return completed.map(end -> Math.max(0, Duration.between(started, end).toMillis()))
        .orElse(0L);
  }

  public String duration() {
    return TimingBreakdown.duration(elapsed());
  }
}

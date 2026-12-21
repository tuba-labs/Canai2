package org.tubalabs.canai.app.metrics.history;

import java.io.IOException;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.metrics.MetricSample;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

@Service
@Slf4j
public final class ResourceHistory {
  private final RestartAdmission admission;
  private final ResourceStore minutes;
  private final ResourceStore hours;
  private volatile boolean writeFailed;

  public ResourceHistory(CanaiRuntimeDirectory runtime, RestartAdmission admission) {
    this.admission = admission;
    final Path root = runtime.path();
    minutes = new ResourceStore(root.resolve("resource-minutes-v1.bin"), Resolution.MINUTE);
    hours = new ResourceStore(root.resolve("resource-hours-v1.bin"), Resolution.HOUR);
  }

  public void record(MetricSample sample) {
    admission.background().ifPresent(permit -> {
      try (permit) {
        final ResourceDbo row = ResourceDbo.of(sample);
        minutes.append(row);
        hours.append(row);
        writeFailed = false;
      } catch (final IOException | RuntimeException failure) {
        if (!writeFailed) {
          log.warn("Could not persist resource history", failure);
        }
        writeFailed = true;
      }
    });
  }

  public ResourceReport report(long from, long to, long now) {
    final boolean recent = from >= Resolution.MINUTE.cutoff(now);
    final ResourceTrend trend = new ResourceTrend(recent ? Resolution.MINUTE : Resolution.HOUR,
        to - from);
    try {
      final ResourceStore store = recent ? minutes : hours;
      store.visit(from, to, now, trend::add);
      return trend.report(writeFailed);
    } catch (final IOException | RuntimeException failure) {
      return trend.report(true);
    }
  }
}

package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.preparation.HarnessStartup;

public record RunSnapshot(UUID id, Instant deadline, State state, OptionalInt progress,
                          Optional<LiveActivity> activity, Optional<RunMeasurement> measurement,
                          Optional<HarnessResult> result, OptionalInt exitCode, Instant finished,
                          Optional<HarnessStartup> startup, RunUsage usage,
                          @JsonInclude(JsonInclude.Include.NON_NULL)
                          SteeringChannel.State steering) {
  RunSnapshot(UUID id, Instant deadline, State state, OptionalInt progress,
      Optional<LiveActivity> activity, Optional<RunMeasurement> measurement,
      Optional<HarnessResult> result, OptionalInt exitCode, Instant finished,
      Optional<HarnessStartup> startup) {
    this(id, deadline, state, progress, activity, measurement, result, exitCode, finished, startup,
        RunUsage.EMPTY, null);
  }

  public RunSnapshot {
    usage = usage == null ? RunUsage.EMPTY : usage;
    startup = startup == null ? Optional.empty() : startup;
  }

  public enum State {
    ACTIVE, SUCCEEDED, FAILED, START_FAILED, CANCELLED, TIMEOUT, UNKNOWN
  }

  static RunSnapshot abandoned(UUID id, Instant deadline) {
    return new RunSnapshot(id, deadline, State.FAILED, OptionalInt.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), OptionalInt.empty(), Instant.now(), Optional.empty());
  }

  static RunSnapshot unknown(UUID id) {
    return new RunSnapshot(id, null, State.UNKNOWN, OptionalInt.empty(), Optional.empty(),
        Optional.empty(), Optional.empty(), OptionalInt.empty(), null, Optional.empty());
  }
}

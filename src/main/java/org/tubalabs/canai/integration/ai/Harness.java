package org.tubalabs.canai.integration.ai;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;

public interface Harness {

  /** A stable identifier for persisted engine choices. */
  String id();

  String name();

  boolean enabled();

  List<EngineChoice> supportedChoices();

  Optional<TokenCost> cost(EngineChoice engineChoice);

  /** Reads the provider's remaining allowances. An empty list means quota is unavailable. */
  default List<HarnessQuota> remainingQuota() throws AgentException {
    return List.of();
  }

  /** Starts an execution and reports launch failures through AgentException. */
  HarnessRun start(HarnessRequest request) throws AgentException;

  default boolean supportsHandover() {
    return false;
  }

  default Optional<RepositoryBaseline> warm(EngineChoice choice, String map) {
    return Optional.empty();
  }

  default int contextWindow(EngineChoice choice) {
    return 0;
  }

  /** Fresh text-only turns without file access, tools, project context or conversation reuse. */
  default boolean supportsTextOnly() {
    return false;
  }

  /** Native compaction of a saved thread, with completion reported through the run. */
  default boolean supportsCompaction() {
    return false;
  }

  default boolean supportsBoardMcp() {
    return false;
  }

  /** True only when the last tool in a completed run reported a Canai testing outage. */
  default boolean testingUnavailable(Path runDirectory) {
    return false;
  }

  /** Routes eligible requests to a separate automatic reviewer. */
  default boolean automaticReview(HarnessRequest.Access access) {
    return false;
  }

  default Duration runTimeout() {
    return Duration.ofHours(1);
  }

  /** Whether the harness is configured to clean up ticket branches in a board repository. */
  default boolean supportsRepositoryCleanup() {
    return false;
  }

  /** checks that the harness functions with a minimal query */
  boolean synAck();

}

package org.tubalabs.canai.integration.ai;

import java.util.List;
import java.util.Optional;

public interface Harness {

  /** A stable identifier for persisted engine choices. */
  String id();

  String name();

  boolean enabled();

  List<EngineChoice> supportedChoices();

  Optional<TokenCost> cost(EngineChoice engineChoice);

  /** Starts an execution and reports launch failures through AgentException. */
  HarnessRun start(HarnessRequest request) throws AgentException;

  /** checks that the harness functions with a minimal query */
  boolean synAck();

}

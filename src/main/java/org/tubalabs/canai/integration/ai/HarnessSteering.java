package org.tubalabs.canai.integration.ai;

import java.util.function.Consumer;

/** Input for one existing turn. The receipt precedes subsequent response callbacks. */
@FunctionalInterface
public interface HarnessSteering {
  enum Delivery {
    ACCEPTED, REJECTED, UNSUPPORTED, UNCONFIRMED
  }

  void send(String input, Consumer<Delivery> receipt);
}

package org.tubalabs.canai.app.agent;

import org.tubalabs.canai.integration.ai.AgentException;

/** A missing service capability, detected before submitting the invocation. */
public final class AgentUpgradeRequired extends AgentException {
  AgentUpgradeRequired(String capability) {
    super("The running agent does not support " + capability
        + ". In App settings → Board defaults → Agent service, select Upgrade agent, then retry.");
  }
}

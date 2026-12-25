package org.tubalabs.canai.app.agent;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Delegate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;

/** Only the managed application wraps adapters. The agent and standalone app use them directly. */
@Component
@ConditionalOnProperty(name = "canai.agent.pid")
@RequiredArgsConstructor
final class AgentHarnesses implements UnaryOperator<Harness> {
  private final ObjectProvider<AgentClient> clients;

  @Override
  public Harness apply(Harness harness) {
    return new Remote(harness);
  }

  @RequiredArgsConstructor
  private final class Remote implements Harness {
    @Delegate(excludes = Executions.class)
    private final Harness adapter;

    private AgentClient client() {
      final AgentClient client = clients.getObject();
      if (!client.canLaunch()) {
        throw new AgentException("Upgrade the agent before starting a new invocation.");
      }
      return client;
    }

    @Override
    public boolean supportsHandover() {
      return true;
    }

    @Override
    public HarnessRun start(HarnessRequest request) {
      final EngineChoice choice = request.choice();
      final HarnessRequest selected = id().equals(choice.harness()) ? request
          : request.toBuilder().choice(choice.toBuilder().harness(id()).build()).build();
      return client().open(selected, runTimeout());
    }

    @Override
    public Optional<RepositoryBaseline> warm(EngineChoice engine, String map) {
      final AgentClient client = client();
      return Optional.ofNullable(AgentJson.decode(client.service().warm(client.owner(), id(),
          AgentJson.encode(engine), map), RepositoryBaseline.class));
    }

    @Override
    public List<HarnessQuota> remainingQuota() {
      try {
        final String data = client().service().quota(id());
        return AgentJson.decode(data, Quotas.class).all();
      } catch (final RuntimeException failure) {
        throw new AgentException("Could not read the managed harness quota.", failure);
      }
    }
  }

  private interface Executions {
    boolean supportsHandover();

    HarnessRun start(HarnessRequest request);

    Optional<RepositoryBaseline> warm(EngineChoice choice, String map);

    List<HarnessQuota> remainingQuota();
  }

  record Quotas(List<HarnessQuota.Percent> percent, List<HarnessQuota.Tokens> tokens) {
    static Quotas of(List<HarnessQuota> quotas) {
      return new Quotas(quotas.stream().filter(HarnessQuota.Percent.class::isInstance)
          .map(HarnessQuota.Percent.class::cast).toList(),
          quotas.stream().filter(HarnessQuota.Tokens.class::isInstance)
              .map(HarnessQuota.Tokens.class::cast).toList());
    }

    List<HarnessQuota> all() {
      return java.util.stream.Stream.<HarnessQuota>concat(percent.stream(), tokens.stream()).toList();
    }
  }
}

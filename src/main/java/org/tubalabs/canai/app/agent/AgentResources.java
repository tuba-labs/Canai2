package org.tubalabs.canai.app.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.settings.ResourceLimitChanged;

/** Local build verification shares capacity with the service's managed MCP connections. */
@RequiredArgsConstructor
public final class AgentResources {
  private final ResourceLeaseManager leases;
  private final Map<UUID, Run> builds = new ConcurrentHashMap<>();

  public record Positions(Map<UUID, Integer> values) {
  }

  public record Build(String board, UUID id, Duration timeout, Instant expires) {
  }

  String apply(String action, String argument) throws InterruptedException {
    return switch (action) {
      case "occupancy" -> AgentJson.encode(leases.occupancy());
      case "observePositions" -> AgentJson.encode(new Positions(leases.observePositions(argument)));
      case "positions" -> AgentJson.encode(new Positions(leases.positions(argument)));
      case "resize" -> {
        leases.resize(new ResourceLimitChanged(Integer.parseInt(argument)));
        yield "";
      }
      case "acquire" -> {
        final Build build = AgentJson.decode(argument, Build.class);
        final Run run = builds.computeIfAbsent(build.id(), id ->
            leases.open(build.board(), id, build.timeout(), build.expires()));
        yield run.acquire().map(UUID::toString).orElse("");
      }
      case "close" -> {
        Optional.ofNullable(builds.remove(UUID.fromString(argument))).ifPresent(Run::close);
        yield "";
      }
      default -> throw new IllegalArgumentException("Unknown resource operation.");
    };
  }
}

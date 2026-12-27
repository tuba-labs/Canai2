package org.tubalabs.canai.app.agent;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import javax.management.ReflectionException;
import javax.management.remote.JMXConnector;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.http.mcp.AgentBoardRoute;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;

/** In-process transport double with the real wire format, run registry and persistence. */
public final class AgentFixture {
  private final AgentService service;

  public Harness remote(AgentClient client, Harness adapter) {
    final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    beans.addBean("agent", client);
    return new AgentHarnesses(beans.getBeanProvider(AgentClient.class)).apply(adapter);
  }

  public AgentFixture(Path root, Harness harness) throws IOException {
    final AgentRuns runs = new AgentRuns(new HarnessRegistry(List.of(harness)),
        new RunStore(Files.createDirectories(root)), request -> {
          throw new AssertionError("Unexpected MCP access.");
        });
    service = new AgentService(root, runs, new AgentResources(ResourceLeaseManager.service()),
        mock(AgentBoardRoute.class), new CountDownLatch(1));
  }

  public AgentClient connect(RestartAdmission gate, BoardSettingsManager settings)
      throws IOException {
    return connect(gate, settings, service);
  }

  public AgentClient withoutApprovals(RestartAdmission gate, BoardSettingsManager settings)
      throws IOException {
    final AgentServiceMBean previous = mock(AgentServiceMBean.class, delegatesTo(service));
    doThrow(new UndeclaredThrowableException(new ReflectionException(
        new NoSuchMethodException("interactiveMcp")))).when(previous).interactiveMcp();
    return connect(gate, settings, previous);
  }

  /** The deployed MCP-only service ignores additions to the invocation envelope. */
  public AgentClient mcpOnly(RestartAdmission gate, BoardSettingsManager settings)
      throws IOException {
    final AgentServiceMBean previous = mock(AgentServiceMBean.class, delegatesTo(service));
    doAnswer(call -> {
      final ObjectNode input = AgentJson.decode(call.getArgument(1), ObjectNode.class);
      input.remove(List.of("interaction", "interactiveCommands"));
      return service.openCall(call.getArgument(0), AgentJson.encode(input), call.getArgument(2),
          call.getArgument(3));
    }).when(previous).openCall(anyString(), anyString(), anyString(), anyString());
    return connect(gate, settings, previous);
  }

  private AgentClient connect(RestartAdmission gate, BoardSettingsManager settings,
      AgentServiceMBean api) throws IOException {
    final AgentClient client = new AgentClient(new LocalJmx<>(mock(JMXConnector.class), api),
        gate, settings);
    client.bind();
    return client;
  }
}

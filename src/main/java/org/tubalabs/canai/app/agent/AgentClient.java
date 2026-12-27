package org.tubalabs.canai.app.agent;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import javax.management.ReflectionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ForkUnavailableException;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.McpConnection;

@Component
@ConditionalOnProperty(name = "canai.agent.pid")
@Slf4j
public final class AgentClient {
  private final LocalJmx<AgentServiceMBean> link;
  private final AgentServiceMBean api;
  private final String owner;
  private final RestartAdmission admission;
  private final BoardSettingsManager settings;

  @Autowired
  AgentClient(@Value("${canai.agent.pid}") long pid, CanaiRuntimeDirectory runtime,
      RestartAdmission admission, BoardSettingsManager settings) throws IOException {
    this(LocalJmx.open(pid, AgentServiceMBean.NAME, AgentServiceMBean.class), admission, settings);
    if (!runtime.path().equals(Path.of(api.runtime()))) {
      link.close();
      throw new IOException("Agent service belongs to another runtime.");
    }
  }

  public AgentClient(LocalJmx<AgentServiceMBean> link, RestartAdmission admission,
      BoardSettingsManager settings) {
    this.link = link;
    api = link.api();
    this.admission = admission;
    this.settings = settings;
    owner = admission.status().instance().toString();
  }

  @EventListener(OwnershipAcquired.class)
  public void bind() throws IOException {
    api.bind(owner, ProcessHandle.current().pid(),
        settings.loadScheduling().maxResourceLeases().orElseThrow());
  }

  @PreDestroy
  void close() throws IOException {
    try {
      api.unbind(owner);
    } finally {
      link.close();
    }
  }

  /** An older service can still finish existing runs. Check before reserving new ones. */
  public boolean canLaunch() {
    return supported(api::executionRequests) && supported(api::forwardsBoardTools);
  }

  public boolean supportsInteractiveMcp() {
    return supported(api::interactiveMcp);
  }

  public boolean supportsCommandApprovals() {
    return supported(api::commandApprovals);
  }

  AgentServiceMBean service() {
    return api;
  }

  String owner() {
    return owner;
  }

  public List<String> pendingCalls() {
    return canLaunch()
        ? List.of(AgentJson.decode(api.pendingCalls(owner), String[].class)) : List.of();
  }

  boolean detachingCalls() {
    return admission.detachingCalls();
  }

  AgentObservation open(HarnessRequest request, Duration timeout) {
    // Older agents also write raw chat replies, including signed download URLs, to disk.
    if (request.interactiveMcp()
        && (request.continuation() == null || !request.continuation().attach())) {
      if (!supportsInteractiveMcp()) {
        throw new AgentUpgradeRequired("investigation chat approvals");
      }
      if (request.interactiveCommands() && !supportsCommandApprovals()) {
        throw new AgentUpgradeRequired("investigation chat command approvals");
      }
    }
    final CallRequest call = CallRequest.of(request, timeout);
    final UUID id = call.run().id();
    final String endpoint = request.mcp().map(link -> link.endpoint().toString()).orElse("");
    final String token = request.mcp().map(McpConnection::token).orElse("");
    final String reply;
    try {
      reply = request.continuation() != null && request.continuation().attach()
          ? api.resumeCall(owner, id.toString(), endpoint, token)
          : api.openCall(owner, AgentJson.encode(call), endpoint, token);
    } catch (final RuntimeException failure) {
      throw new AgentException("Could not open the managed invocation.", failure);
    }
    if ("FORK_UNAVAILABLE".equals(reply)) {
      throw new ForkUnavailableException();
    }
    final AgentObservation run = observe(id, () -> reply);
    run.watch(new CallObserver(this, id, request));
    return run;
  }

  private boolean supported(Supplier<Boolean> capability) {
    try {
      return capability.get();
    } catch (final UndeclaredThrowableException failure) {
      if (failure.getCause() instanceof ReflectionException missing
          && missing.getCause() instanceof NoSuchMethodException) {
        return false;
      }
      throw failure;
    }
  }

  public String resources(String action, String argument) {
    return api.resources(owner, action, argument);
  }

  public List<RunReceiptDbo> outstanding() {
    return List.of(AgentJson.decode(api.outstanding(), RunReceiptDbo[].class));
  }

  public AgentObservation submit(RunSubmission submission) {
    return observe(submission.id(), () -> api.submit(owner, AgentJson.encode(submission)));
  }

  public AgentObservation attach(UUID id) {
    return observe(id, () -> api.inspect(id.toString()));
  }

  public boolean known(UUID id) {
    final RunSnapshot snapshot = AgentJson.decode(api.inspect(id.toString()), RunSnapshot.class);
    return snapshot.id().equals(id) && snapshot.state() != RunSnapshot.State.UNKNOWN;
  }

  private AgentObservation observe(UUID id, Supplier<String> operation) {
    final RunSnapshot initial;
    try {
      initial = AgentJson.decode(operation.get(), RunSnapshot.class);
    } catch (final RuntimeException uncertain) {
      log.error("Agent run {} unconfirmed ({}). Inspect retained service state before retry.",
          id, uncertain.getClass().getSimpleName());
      throw new RunDetached();
    }
    return new AgentObservation(api, owner, admission, id, initial);
  }

  public void acknowledge(UUID id) {
    api.acknowledge(owner, id.toString());
  }
}

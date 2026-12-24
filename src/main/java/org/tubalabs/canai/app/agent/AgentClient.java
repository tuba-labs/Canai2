package org.tubalabs.canai.app.agent;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.nio.file.Path;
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

  /** Older services can advertise testing tools while still enforcing obsolete schemas. */
  public boolean testingTools() {
    return supported(api::forwardsBoardTools);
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
    final RunSubmission compatible = submission.repositoryFork().isPresent()
        && !supported(api::repositoryForks)
        ? new RunSubmission(submission.board(), submission.request(), submission.workspace(),
            submission.directory(), submission.access(), submission.operation(),
            submission.timeout())
        : submission;
    return observe(submission.id(), () -> api.submit(owner, AgentJson.encode(compatible)));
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
      log.error("Agent run {} unconfirmed. Inspect retained service state before retry.", id);
      throw new RunDetached();
    }
    return new AgentObservation(api, owner, admission, id, initial);
  }

  public void acknowledge(UUID id) {
    api.acknowledge(owner, id.toString());
  }
}

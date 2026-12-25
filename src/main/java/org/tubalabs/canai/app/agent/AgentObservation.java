package org.tubalabs.canai.app.agent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.RunSnapshot.State;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.AgentExitException;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.activity.LiveActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.preparation.HarnessStartup;

@Slf4j
public final class AgentObservation implements HarnessRun {
  private final AgentServiceMBean api;
  private final String owner;
  private final RestartAdmission admission;
  private final UUID id;
  private final CompletableFuture<HarnessResult> result = new CompletableFuture<>();
  private volatile RunSnapshot snapshot;

  AgentObservation(AgentServiceMBean api, String owner, RestartAdmission admission, UUID id,
      RunSnapshot initial) {
    this.api = api;
    this.owner = owner;
    this.admission = admission;
    this.id = id;
    snapshot = initial;
  }

  public boolean listening() {
    final RunSnapshot current = snapshot;
    return current.state() == State.ACTIVE && current.steering() != null
        && current.steering().listening();
  }

  public Delivery steer(SteeringChannel.Post post) {
    return listening() ? Delivery.valueOf(api.steer(owner, id.toString(), AgentJson.encode(post)))
        : Delivery.REJECTED;
  }

  public HarnessResult collect() {
    return collect(message -> {});
  }

  public HarnessResult collect(Consumer<SteeringChannel.Message> save) {
    return collect(save, Optional.empty());
  }

  void watch(CallObserver observer) {
    Thread.startVirtualThread(() -> {
      try {
        collect(observer::message, Optional.of(observer));
      } catch (final RuntimeException failure) {
        result.completeExceptionally(failure);
      } finally {
        if (snapshot.state() != State.ACTIVE && snapshot.state() != State.UNKNOWN) {
          try {
            api.acknowledge(owner, id.toString());
          } catch (final RuntimeException unavailable) {
            log.warn("Call acknowledgement pending for {}", id);
          }
        }
      }
    });
  }

  private HarnessResult collect(Consumer<SteeringChannel.Message> save,
      Optional<CallObserver> observer) {
    try {
      int saved = 0;
      while (id.equals(snapshot.id())) {
        observer.ifPresent(stream -> stream.update(this));
        if (snapshot.steering() != null) {
          final List<SteeringChannel.Message> messages = snapshot.steering().messages();
          while (saved < messages.size()) {
            save.accept(messages.get(saved++));
          }
        }
        if (snapshot.state() != State.ACTIVE) {
          break;
        }
        if (observer.map(CallObserver::detach).orElseGet(admission::detaching)) {
          throw new RunDetached();
        }
        Thread.sleep(250);
        snapshot = AgentJson.decode(api.inspect(id.toString()), RunSnapshot.class);
      }
    } catch (final InterruptedException interrupted) {
      result.completeExceptionally(interrupted);
      Thread.currentThread().interrupt();
      cancel();
      throw new RunDetached();
    } catch (final RuntimeException uncertain) {
      result.completeExceptionally(uncertain);
      throw new RunDetached();
    }
    if (snapshot.state() == State.UNKNOWN || !id.equals(snapshot.id())) {
      log.error("Unknown agent run {}. Preserve workspace and reconcile service receipts.", id);
      result.completeExceptionally(new RunDetached());
      throw new RunDetached();
    }
    if (snapshot.state() != State.SUCCEEDED) {
      final AgentException failure = failure();
      result.completeExceptionally(failure);
      throw failure;
    }
    final HarnessResult reply = snapshot.result().orElseThrow();
    result.complete(reply);
    return reply;
  }

  private AgentException failure() {
    if (snapshot.state() == State.TIMEOUT) {
      return new AgentException("Agent deadline elapsed.", new TimeoutException());
    }
    return snapshot.exitCode().isPresent()
        ? new AgentExitException(snapshot.exitCode().getAsInt(), "Agent exited.")
        : new AgentException("Agent failed.");
  }

  public Optional<HarnessStartup> startup() {
    return snapshot.startup();
  }

  @Override
  public Optional<Instant> firstModelRequest() {
    return startup().flatMap(HarnessStartup::firstRequest);
  }

  public int repositoryBytes() {
    try {
      return api.repositoryBytes(id.toString());
    } catch (final RuntimeException unavailable) {
      return -1;
    }
  }

  public RunUsage usage() {
    return snapshot.usage();
  }

  public Instant finished() {
    return snapshot.finished();
  }

  public boolean cancelled() {
    return snapshot.state() == State.CANCELLED;
  }

  public boolean launchFailed() {
    return snapshot.state() == State.START_FAILED;
  }

  @Override
  public CompletableFuture<HarnessResult> completion() {
    return result;
  }

  @Override
  public void cancel() {
    api.cancel(owner, id.toString());
  }

  @Override
  public OptionalInt progress() {
    return snapshot.progress();
  }

  @Override
  public Optional<LiveActivity> activity() {
    return snapshot.activity();
  }

  @Override
  public Optional<RunMeasurement> measurement() {
    return snapshot.measurement();
  }
}

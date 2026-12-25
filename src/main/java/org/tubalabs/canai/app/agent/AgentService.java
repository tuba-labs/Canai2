package org.tubalabs.canai.app.agent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.http.mcp.AgentBoardRoute;

@RequiredArgsConstructor
final class AgentService implements AgentServiceMBean {
  private final Path directory;
  private final AgentRuns runs;
  private final AgentResources resources;
  private final AgentBoardRoute route;
  private final CountDownLatch stopped;
  private String owner;

  @Override
  public boolean testingTools() {
    return true;
  }

  @Override
  public boolean forwardsBoardTools() {
    return true;
  }

  @Override
  public boolean repositoryForks() {
    return true;
  }

  @Override
  public int repositoryBytes(String run) {
    return runs.repositoryBytes(UUID.fromString(run));
  }

  @Override
  public String runtime() {
    return directory.toString();
  }

  @Override
  public synchronized void bind(String instance, long pid, int capacity) {
    try {
      route.bind(pid);
      resources.apply("resize", Integer.toString(capacity));
      owner = instance;
    } catch (final IOException | InterruptedException failure) {
      throw new IllegalStateException("Cannot establish agent callback.", failure);
    }
  }

  @Override
  public synchronized void unbind(String instance) {
    if (instance.equals(owner)) {
      owner = null;
      route.close();
    }
  }

  private synchronized void requireOwner(String instance) {
    if (!instance.equals(owner)) {
      throw new IllegalStateException("Stale agent client.");
    }
  }

  @Override
  public synchronized String submit(String instance, String request) {
    requireOwner(instance);
    try {
      return AgentJson.encode(runs.submit(AgentJson.decode(request, RunSubmission.class)));
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  @Override
  public String steer(String instance, String run, String post) {
    final CompletableFuture<?> delivery;
    synchronized (this) {
      requireOwner(instance);
      delivery = runs.steer(UUID.fromString(run),
          AgentJson.decode(post, SteeringChannel.Post.class));
    }
    return delivery.join().toString();
  }

  @Override
  public String inspect(String run) {
    try {
      return AgentJson.encode(runs.inspect(UUID.fromString(run)));
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  @Override
  public String outstanding() {
    try {
      return AgentJson.encode(runs.outstanding());
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  @Override
  public synchronized void cancel(String instance, String run) {
    requireOwner(instance);
    runs.cancel(UUID.fromString(run));
  }

  @Override
  public synchronized void acknowledge(String instance, String run) {
    requireOwner(instance);
    try {
      runs.acknowledge(UUID.fromString(run));
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  @Override
  public String resources(String instance, String action, String argument) {
    requireOwner(instance);
    try {
      return resources.apply(action, argument);
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrupted);
    }
  }

  @Override
  public void confirmStopped(String run, String board, String ticket) {
    try {
      runs.confirmStopped(UUID.fromString(run), board, new TicketId(ticket));
    } catch (final IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  @Override
  public void drain() {
    try {
      runs.drain();
      stopped.countDown();
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrupted);
    }
  }
}

package org.tubalabs.canai.http.mcp;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.LocalJmx;

/** One board process per binding. A reconnect cannot replace a newer board or undo an unbind. */
@Slf4j
final class BoardCallbackLink implements AutoCloseable {
  private final Connector connector;
  private LocalJmx<AgentBoardMBean> current;
  private boolean closed;
  private boolean connecting;
  private long lastFailure;

  @FunctionalInterface
  interface Connector {
    LocalJmx<AgentBoardMBean> open() throws IOException;
  }

  static BoardCallbackLink attach(long pid) throws IOException {
    final ProcessHandle board = ProcessHandle.of(pid)
        .orElseThrow(() -> new IOException("Board process no longer exists."));
    return new BoardCallbackLink(() -> {
      if (!board.isAlive()) {
        throw new IOException("Board process has exited.");
      }
      final LocalJmx<AgentBoardMBean> link =
          LocalJmx.open(pid, AgentBoardMBean.NAME, AgentBoardMBean.class);
      if (!board.isAlive()) {
        link.close();
        throw new IOException("Board process changed during attachment.");
      }
      return link;
    });
  }

  BoardCallbackLink(Connector connector) throws IOException {
    this.connector = connector;
    current = connector.open();
  }

  synchronized Optional<BoardCallback> connection() {
    if (!closed && current == null && !connecting
        && (lastFailure == 0 || System.nanoTime() - lastFailure >= TimeUnit.SECONDS.toNanos(1))) {
      connecting = true;
      Thread.startVirtualThread(this::reconnect);
    }
    return Optional.ofNullable(current).map(board -> new BoardCallback(this, board));
  }

  synchronized boolean active(LocalJmx<AgentBoardMBean> board) {
    return current == board;
  }

  private void reconnect() {
    try {
      final LocalJmx<AgentBoardMBean> next = connector.open();
      synchronized (this) {
        if (!closed) {
          current = next;
          lastFailure = 0;
          log.info("Restored the agent connection to the board.");
          return;
        }
      }
      next.close();
    } catch (final IOException | RuntimeException unavailable) {
      synchronized (this) {
        lastFailure = System.nanoTime();
      }
      log.debug("Board callback still unavailable.", unavailable);
    } finally {
      synchronized (this) {
        connecting = false;
      }
    }
  }

  synchronized void disconnected(LocalJmx<AgentBoardMBean> failed, Throwable cause) {
    if (current == failed) {
      log.warn("Lost the agent connection to the board. Waiting to reconnect.", cause);
      current = null;
      Thread.startVirtualThread(() -> release(failed));
    }
  }

  @Override
  public void close() {
    final LocalJmx<AgentBoardMBean> previous;
    synchronized (this) {
      closed = true;
      previous = current;
      current = null;
    }
    if (previous != null) {
      release(previous);
    }
  }

  private static void release(LocalJmx<AgentBoardMBean> link) {
    try {
      link.close();
    } catch (final IOException failure) {
      log.debug("Previous board listener disconnected.", failure);
    }
  }
}

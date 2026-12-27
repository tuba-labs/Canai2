package org.tubalabs.canai.http.mcp;

import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import javax.management.InstanceNotFoundException;
import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;
import org.tubalabs.canai.app.agent.LocalJmx;

/** A missing callback is safe to wait for. Only reads can be repeated after a lost reply. */
record BoardCallback(BoardCallbackLink link, LocalJmx<AgentBoardMBean> board)
    implements AgentBoardMBean {
  @Override
  public String tools(String request) {
    try {
      return board.api().tools(request);
    } catch (final UndeclaredThrowableException failure) {
      disconnect(failure);
      return "";
    }
  }

  @Override
  public String interact(String request) {
    try {
      return board.api().interact(request);
    } catch (final UndeclaredThrowableException failure) {
      disconnect(failure);
      return "";
    }
  }

  @Override
  public String read(String request) {
    try {
      return board.api().read(request);
    } catch (final UndeclaredThrowableException failure) {
      disconnect(failure);
      return "";
    }
  }

  boolean readyForTesting() {
    try {
      // A stale connection can fail before a Git request is sent. Probe without side effects.
      return board.connection().getMBeanServerConnection().isRegistered(new ObjectName(NAME))
          && link.active(board);
    } catch (final IOException disconnected) {
      link.disconnected(board, disconnected);
      return false;
    } catch (final MalformedObjectNameException invalid) {
      throw new IllegalStateException(invalid);
    }
  }

  @Override
  public String execute(String request) {
    try {
      return board.api().execute(request);
    } catch (final UndeclaredThrowableException failure) {
      disconnect(failure);
      // The board may already have changed Git. Reconnect for reconciliation, never redispatch.
      return "UNAVAILABLE";
    }
  }

  @Override
  public String integrate(String request) {
    throw new UnsupportedOperationException("Only previous agents use the typed callback.");
  }

  @Override
  public boolean report(String observation) {
    try {
      return board.api().report(observation);
    } catch (final UndeclaredThrowableException failure) {
      disconnect(failure);
      // A lost response may have been counted already.
      return true;
    }
  }

  private void disconnect(UndeclaredThrowableException failure) {
    if (failure.getCause() instanceof IOException
        || failure.getCause() instanceof InstanceNotFoundException) {
      link.disconnected(board, failure.getCause());
    } else {
      throw failure;
    }
  }
}

package org.tubalabs.canai.integration.git;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.tubalabs.canai.tools.StrictDouble.strict;

import java.io.IOException;
import java.util.Optional;

/** Model the independent data checkout and its optional shared branch. */
public final class OfflineBoardHistory {
  public final BoardHistory history = strict(BoardHistory.class);
  private final CommitGraph graph = new CommitGraph();
  private String local = graph.commit();
  private String remote = local;
  private boolean offline;
  private boolean loseAck;

  public OfflineBoardHistory() throws IOException {
    doAnswer(call -> local).when(history).checkpoint(any(), any());
    doAnswer(call -> synchronize(call.getArgument(2)))
        .when(history).synchronize(any(), any(), any());
    doAnswer(call -> {
      final String incoming = call.getArgument(2);
      if (!local.equals(call.getArgument(1)) || !graph.includes(incoming, local)) {
        throw new GitCheckoutException("Board changed while fetching.");
      }
      local = incoming;
      return null;
    }).when(history).advance(any(), any(), any());
  }

  public String localChange() {
    local = graph.commit(local);
    return local;
  }

  public String remoteChange() {
    remote = graph.commit(remote);
    return remote;
  }

  public void offline(boolean unavailable) {
    offline = unavailable;
  }

  public void loseNextAcknowledgement() {
    loseAck = true;
  }

  private Optional<String> synchronize(String head) {
    if (offline) {
      throw new GitCheckoutException("Board remote unavailable.");
    }
    if (head.equals(remote)) {
      return Optional.empty();
    }
    if (graph.includes(remote, head)) {
      return Optional.of(remote);
    }
    if (!graph.includes(head, remote)) {
      throw new GitCheckoutException("Board histories diverged.");
    }
    remote = head;
    if (loseAck) {
      loseAck = false;
      throw new GitCheckoutException("Board publication unconfirmed.");
    }
    return Optional.empty();
  }
}

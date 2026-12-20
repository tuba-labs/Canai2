package org.tubalabs.canai.integration.notification.matrix.session;

import java.util.List;

/** One atomic key-query result from the SDK. Never used by delivery to authorize a recipient. */
public record MatrixInventoryDbo(String identity, long checked, List<Key> devices) {
  public record Key(String account, String device, String fingerprint, boolean absent,
                    boolean missingSession) {
    @Override
    public String toString() {
      return "[private Matrix device key]";
    }
  }

  @Override
  public String toString() {
    return "[private Matrix device query]";
  }
}

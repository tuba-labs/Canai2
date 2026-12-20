package org.tubalabs.canai.integration.notification.matrix.session;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A single explicit trust decision, bound to the exact session and device key shown. */
public record MatrixTrust(UUID revision, String account, String device, String fingerprint,
                          boolean verify) {

  MatrixSessionDbo apply(MatrixSessionDbo row, MatrixReview review) {
    final Map<String, Map<String, String>> trusted = new LinkedHashMap<>(row.trusted());
    final Map<String, String> devices = new LinkedHashMap<>(trusted.getOrDefault(account, Map.of()));
    if (verify) {
      if (!review.encrypted() || !matches(review)) {
        throw new IllegalArgumentException("Device changed. Refresh and compare the new key.");
      }
      devices.put(device, fingerprint);
    } else if (!devices.remove(device, fingerprint)) {
      throw new IllegalArgumentException("Trust changed. Refresh devices.");
    }
    if (devices.isEmpty()) {
      trusted.remove(account);
    } else {
      trusted.put(account, devices);
    }
    return row.toBuilder().trusted(trusted).revision(UUID.randomUUID()).build();
  }

  private boolean matches(MatrixReview review) {
    return !device.isEmpty() && fingerprint.matches("[A-Za-z0-9+/]{43}")
        && review.accounts().getOrDefault(account, List.of()).stream().anyMatch(recipient ->
            recipient.device().equals(device) && recipient.fingerprint().equals(fingerprint));
  }

  @Override
  public String toString() {
    return "[private Matrix trust decision]";
  }
}

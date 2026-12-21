package org.tubalabs.canai.integration.notification.matrix.session;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/** Board-only view. A previously trusted key is never substituted for a missing current key. */
public record MatrixReview(UUID revision, String sender, String device, String identity,
                           String checked, boolean encrypted, boolean plainAllowed,
                           Map<String, List<Recipient>> accounts) {
  static MatrixReview from(MatrixSessionDbo row, String room, boolean encrypted,
      boolean trustAllDevices, Optional<MatrixInventoryDbo> snapshot) {
    final Map<String, List<Recipient>> accounts = new TreeMap<>();
    for (final MatrixInventoryDbo.Key key : snapshot.map(MatrixInventoryDbo::devices)
        .orElse(List.of())) {
      final String saved = row.trusted().getOrDefault(key.account(), Map.of())
          .getOrDefault(key.device(), "");
      if (key.absent() && saved.isEmpty()) {
        continue;
      }
      final boolean automatic = trustAllDevices && saved.isEmpty() && !key.fingerprint().isEmpty();
      accounts.computeIfAbsent(key.account(), ignored -> new ArrayList<>())
          .add(new Recipient(key.device(), key.fingerprint(), saved, key.missingSession(),
              automatic));
    }
    return new MatrixReview(row.revision(), row.sender(), row.device(),
        snapshot.map(MatrixInventoryDbo::identity).orElse(""),
        snapshot.map(data -> Instant.ofEpochMilli(data.checked()).truncatedTo(ChronoUnit.SECONDS)
            .toString().replace('T', ' ').replace("Z", " UTC")).orElse(""),
        encrypted, !encrypted && row.plainRooms().contains(room), accounts);
  }

  public String protection() {
    if (encrypted) {
      return "Encrypted room";
    }
    return plainAllowed ? "Unencrypted delivery allowed" : "Encryption required";
  }

  public boolean ready() {
    return encrypted && !accounts.isEmpty() && blockers().isEmpty();
  }

  public boolean canTest(boolean trustAllDevices) {
    return plainAllowed || ready() || encrypted && trustAllDevices && identity.isEmpty();
  }

  public long verifiedCount() {
    return accounts.values().stream().flatMap(List::stream).filter(Recipient::trusted).count();
  }

  public long automaticCount() {
    return accounts.values().stream().flatMap(List::stream).filter(Recipient::automatic).count();
  }

  public List<String> blockers() {
    final List<String> result = new ArrayList<>();
    accounts.forEach((account, recipients) -> {
      for (final Recipient recipient : recipients) {
        if (!recipient.ready()) {
          result.add(account + " · " + recipient.label() + " · " + recipient.status());
        }
      }
    });
    return result;
  }

  public record Recipient(String device, String fingerprint, String saved, boolean missingSession,
                          boolean automatic) {
    public String label() {
      return device.isEmpty() ? "No device keys" : device;
    }

    public boolean trusted() {
      return !fingerprint.isEmpty() && fingerprint.equals(saved);
    }

    public boolean ready() {
      return (trusted() || automatic) && !missingSession;
    }

    public String status() {
      if (missingSession && (trusted() || automatic)) {
        return "Missing session keys";
      }
      if (fingerprint.isEmpty()) {
        return "Missing";
      }
      if (automatic) {
        return "Automatically accepted";
      }
      return trusted() ? "Trusted · Manually verified" : saved.isEmpty() ? "Unverified" : "Changed";
    }

    @Override
    public String toString() {
      return "[private Matrix recipient]";
    }
  }

  @Override
  public String toString() {
    return "[private Matrix review]";
  }
}

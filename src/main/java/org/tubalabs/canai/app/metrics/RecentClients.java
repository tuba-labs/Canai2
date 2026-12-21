package org.tubalabs.canai.app.metrics;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;

/** Most recent request first. Access is serialized by MetricsService. */
final class RecentClients {
  private static final int LIMIT = 1024;
  private final SequencedMap<String, ClientActivity> clients = new LinkedHashMap<>();

  void record(String ip, long now, long cutoff) {
    final ClientActivity previous = clients.get(ip);
    clients.putFirst(ip, previous == null || previous.lastActive() <= cutoff
        || previous.lastActive() > now
        ? new ClientActivity(ip, now, now)
        : previous.toBuilder().lastActive(now).build());
    if (clients.size() > LIMIT) {
      clients.pollLastEntry();
    }
  }

  void expire(long cutoff, long now) {
    clients.values().removeIf(client -> client.lastActive() <= cutoff || client.lastActive() > now);
  }

  List<ClientActivity> snapshot() {
    return List.copyOf(clients.values());
  }
}

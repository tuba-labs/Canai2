package org.tubalabs.canai.app.notification.delivery;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Repository;
import org.tubalabs.canai.app.notification.delivery.DeliveryDbo.Conversation;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.notification.Notification.Event;
import org.tubalabs.canai.tools.RepositoryFiles;

@Repository
@RequiredArgsConstructor
final class DeliveryRepository {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;
  private final Map<UUID, DeliveryDbo> pending = new HashMap<>();
  private final Map<Conversation, DeliveryDbo> parents = new HashMap<>();
  private final Map<TestKey, DeliveryDbo> tests = new HashMap<>();
  private boolean loaded;

  @EventListener(OwnershipAcquired.class)
  synchronized void reset() {
    loaded = false;
    pending.clear();
    parents.clear();
    tests.clear();
  }

  private Path directory() {
    return runtime.path().resolve("notifications/deliveries");
  }

  private void load() throws IOException {
    if (!loaded) {
      reset();
      final RepositoryFiles files = new RepositoryFiles(runtime.path());
      for (final Path file : files.entries(directory())) {
        if (file.getFileName().toString().endsWith(".yml")) {
          final DeliveryDbo row = yaml.load(file, DeliveryDbo.class).orElseThrow();
          if (!file.equals(directory().resolve(row.id() + ".yml"))) {
            throw new IOException("Delivery identity mismatch.");
          }
          index(row);
        }
      }
      loaded = true;
    }
  }

  synchronized boolean enqueue(DeliveryDbo row) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path file = directory().resolve(row.id() + ".yml");
    if (!files.regular(file)) {
      files.createDirectories(directory());
      save(row);
      return true;
    }
    return false;
  }

  /** The lead was replaced with its body, or another revision can now take its turn. */
  synchronized boolean hasSuccessor(DeliveryDbo previous) {
    if (previous.article().isEmpty()) {
      return false;
    }
    final DeliveryDbo current = pending.get(previous.id());
    if (current != null) {
      return !previous.message().bodyReply() && current.message().bodyReply();
    }
    final Conversation conversation = previous.conversation();
    return pending.values().stream().anyMatch(row -> row.conversation().equals(conversation));
  }

  synchronized void save(DeliveryDbo row) throws IOException {
    yaml.save(directory().resolve(row.id() + ".yml"), row);
    if (loaded) {
      index(row);
    }
  }

  private void index(DeliveryDbo row) {
    if (row.complete()) {
      pending.remove(row.id());
    } else {
      pending.put(row.id(), row);
    }
    if (row.article().isPresent() && row.rootReceipt().isPresent()) {
      parents.merge(row.conversation(), row,
          (a, b) -> a.revision() > b.revision() ? a : b);
    }
    if (row.message().event() == Event.TEST) {
      tests.merge(new TestKey(row.board(), row.destination()), row,
          (a, b) -> a.created() > b.created() ? a : b);
    }
  }

  synchronized Collection<DeliveryDbo> pending() throws IOException {
    load();
    return List.copyOf(pending.values());
  }

  synchronized Optional<String> parent(Conversation conversation) throws IOException {
    load();
    return Optional.ofNullable(parents.get(conversation)).flatMap(DeliveryDbo::rootReceipt);
  }

  synchronized Optional<DeliveryDbo> test(String board, UUID destination) throws IOException {
    load();
    return Optional.ofNullable(tests.get(new TestKey(board, destination)));
  }

  private record TestKey(String board, UUID destination) {
  }
}

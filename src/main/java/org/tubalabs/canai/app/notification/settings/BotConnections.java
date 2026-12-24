package org.tubalabs.canai.app.notification.settings;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.notification.DeliveryReady;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.BotVerification;

@Service
@RequiredArgsConstructor
public final class BotConnections {
  private final BotConnectionRepository repository;
  private final BotVerification verification;
  private final ApplicationEventPublisher events;

  public List<View> list(String board) throws IOException {
    return load(board).values().stream()
        .map(bot -> new View(bot.id(), bot.revision(), bot.provider(), bot.name()))
        .sorted(Comparator.comparing(View::name, String.CASE_INSENSITIVE_ORDER)).toList();
  }

  synchronized Map<UUID, BotConnectionDbo> load(String board) throws IOException {
    return repository.load(board);
  }

  public void save(String board, Optional<UUID> id, Optional<UUID> revision, String provider,
      String name, String token) throws IOException {
    final String label = name.strip();
    final Optional<BotConnectionDbo> saved = checked(board, id, revision, provider, label, token);
    final BotConnectionDbo bot;
    if (token.isBlank()) {
      bot = saved.orElseThrow(() -> new InvalidSetting("botToken", "Enter a bot token."))
          .toBuilder().name(label).revision(UUID.randomUUID()).build();
    } else {
      // No settings lock across provider I/O. Recheck revision and uniqueness before publishing.
      final String identity = verification.identity(provider, token);
      if (saved.isPresent() && !saved.get().identity().equals(identity)) {
        throw new InvalidSetting("botToken", "This token belongs to a different bot. "
            + "Create a new connection and switch destinations individually.");
      }
      bot = saved.map(previous -> previous.toBuilder().name(label).token(token)
          .revision(UUID.randomUUID()).build()).orElseGet(() -> new BotConnectionDbo(
              board, UUID.randomUUID(), UUID.randomUUID(), provider, label, identity, token));
    }
    synchronized (this) {
      checked(board, id, revision, provider, label, token);
      repository.save(bot);
    }
    events.publishEvent(new DeliveryReady());
  }

  private Optional<BotConnectionDbo> checked(String board, Optional<UUID> id,
      Optional<UUID> revision, String provider, String name, String token) throws IOException {
    final Map<UUID, BotConnectionDbo> bots = load(board);
    final Optional<BotConnectionDbo> saved = id.map(bots::get);
    if (id.isPresent() != saved.isPresent()
        || !saved.map(BotConnectionDbo::revision).equals(revision)
        || saved.isPresent() && !provider.equals(saved.get().provider())) {
      throw new IllegalArgumentException("Reopen the bot connection on this board.");
    }
    if (name.isBlank() || name.length() > 80 || bots.values().stream().anyMatch(bot ->
        !id.equals(Optional.of(bot.id())) && name.equalsIgnoreCase(bot.name()))) {
      throw new InvalidSetting("name", "Use a unique connection name of 1 to 80 characters.");
    }
    if (!token.isBlank() && name.contains(token)
        || bots.values().stream().anyMatch(bot -> name.contains(bot.token()))) {
      throw new InvalidSetting("name", "Keep tokens out of connection names.");
    }
    return saved;
  }

  synchronized void remove(String board, UUID id, UUID revision) throws IOException {
    final BotConnectionDbo bot = repository.load(board).get(id);
    if (bot == null || !revision.equals(bot.revision())) {
      throw new IllegalArgumentException("Reopen the bot connection on this board.");
    }
    repository.remove(board, id);
  }

  public record View(UUID id, UUID revision, String provider, String name) {
  }
}

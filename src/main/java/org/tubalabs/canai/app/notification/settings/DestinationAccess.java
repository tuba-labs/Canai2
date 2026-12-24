package org.tubalabs.canai.app.notification.settings;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;

/** Linked destinations persist the channel and reference only. Resolve tokens for use in memory. */
record DestinationAccess(Access stored, Optional<UUID> bot) {
  static DestinationAccess merge(Optional<DestinationDbo> same, Access input, boolean clear,
      Optional<UUID> selected) {
    if (selected.isPresent() && (clear || !input.credential().isBlank())) {
      throw new InvalidSetting("botConnection", "Select a saved bot or enter a separate token.");
    }
    final Optional<UUID> bot = selected.or(() -> same.filter(row -> input.credential().isBlank())
        .flatMap(DestinationDbo::botConnection));
    final Access previous = same.map(DestinationDbo::access).orElse(new Access("", ""));
    final String credential = input.credential().isBlank()
        ? previous.credential() : input.credential();
    final Access access = input.toBuilder()
        .address(input.address().isBlank() ? previous.address() : input.address())
        .credential(bot.isPresent() ? "" : credential)
        .build();
    return new DestinationAccess(access, bot);
  }

  void validate(Destination destination, NotificationProvider provider,
      Map<UUID, BotConnectionDbo> bots, boolean clear) {
    final boolean cleared = clear && stored.address().isEmpty() && stored.credential().isEmpty();
    if (cleared && destination.enabled() && provider.validationError(stored).isPresent()) {
      throw new InvalidSetting("enabled", "Disable notifications before clearing access.");
    }
    if (destination.enabled() || !cleared) {
      final Access resolved = resolve(destination, bots);
      provider.validate(resolved);
      if (bot.isPresent() && (destination.name().contains(resolved.credential())
          || destination.canaiUrl().contains(resolved.credential()))) {
        final String field = destination.name().contains(resolved.credential())
            ? "name" : "canaiUrl";
        throw new InvalidSetting(field, "Keep credentials out of the name and Canai URL.");
      }
    }
  }

  private Access resolve(Destination destination, Map<UUID, BotConnectionDbo> bots) {
    if (bot.isEmpty()) {
      return stored;
    }
    final BotConnectionDbo connection = bots.get(bot.get());
    if (connection == null || !connection.provider().equals(destination.provider())) {
      throw new InvalidSetting("botConnection",
          "Choose a saved bot for this provider on this board.");
    }
    return stored.toBuilder().credential(connection.token()).build();
  }

  boolean sameRoute(DestinationDbo previous) {
    return previous.access().address().equals(stored.address())
        && previous.botConnection().equals(bot);
  }
}

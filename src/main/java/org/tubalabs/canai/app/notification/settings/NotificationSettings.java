package org.tubalabs.canai.app.notification.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.notification.DeliveryReady;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixConnection;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRoute;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixTrust;

@Service
public final class NotificationSettings {
  private final DestinationRepository repository;
  private final Map<String, NotificationProvider> providers;
  private final ApplicationEventPublisher events;
  private final MatrixSessions sessions;
  private final BotConnections bots;

  NotificationSettings(DestinationRepository repository, List<NotificationProvider> providers,
      ApplicationEventPublisher events, MatrixSessions sessions, BotConnections bots) {
    this.repository = repository;
    this.events = events;
    this.sessions = sessions;
    this.bots = bots;
    this.providers = providers.stream().collect(Collectors.toUnmodifiableMap(
        NotificationProvider::id, Function.identity()));
  }

  public List<String> providers() {
    return providers.keySet().stream().sorted().toList();
  }

  private Destinations effective(String board) throws IOException {
    return effective(board, false);
  }

  private Destinations effective(String board, boolean selectingBot) throws IOException {
    final Map<UUID, DestinationDbo> rows = new LinkedHashMap<>();
    repository.load("", rows);
    final Set<UUID> defaults = Set.copyOf(rows.keySet());
    if (!board.isEmpty()) {
      repository.load(board, rows);
    }
    final boolean linked = rows.values().stream().anyMatch(row -> row.botConnection().isPresent());
    return new Destinations(rows, defaults, selectingBot || linked ? bots.load(board) : Map.of(),
        repository.shares(board, rows.values()));
  }

  public synchronized List<View> list(String board) throws IOException {
    final Destinations destinations = effective(board);
    return destinations.rows().values().stream()
        .map(row -> new View(row.destination(), destinations.route(row), destinations.revision(row),
            !board.equals(row.board()), !row.board().isEmpty()
                && destinations.defaults().contains(row.destination().id()),
            !row.access().address().isBlank() || destinations.share(row).isPresent(),
            row.problemSubscription(), row.matrixSession(), row.access().trustAllDevices(),
            row.botConnection(), destinations.share(row).map(share -> share.sender().board())))
        .sorted(Comparator.comparing(view -> view.destination().name(),
            String.CASE_INSENSITIVE_ORDER)).toList();
  }

  public synchronized Optional<Target> target(String board, UUID id) throws IOException {
    final Destinations destinations = effective(board);
    final DestinationDbo row = destinations.rows().get(id);
    if (row == null) {
      return Optional.empty();
    }
    return Optional.of(new Target(row.destination(), destinations.route(row),
        destinations.revision(row), destinations.access(row),
        Optional.ofNullable(providers.get(row.destination().provider()))));
  }

  public synchronized MatrixRoute matrixRoute(String board, UUID id, UUID revision)
      throws IOException {
    final DestinationDbo row = effective(board).rows().get(id);
    if (row == null || !board.equals(row.board()) || row.matrixSession().isEmpty()
        || !revision.equals(row.revision())) {
      throw new IllegalArgumentException("Reopen the saved Matrix destination on this board.");
    }
    return MatrixRoute.parse(row.access()).orElseThrow();
  }

  synchronized void trust(String board, UUID id, UUID revision, MatrixTrust decision)
      throws IOException {
    sessions.trust(matrixRoute(board, id, revision), decision);
  }

  public synchronized void connect(String board, Destination destination, Optional<UUID> revision,
      MatrixConnection connection, boolean trustAllDevices) throws IOException {
    final boolean changed = sessions.install(board, connection,
        access -> persist(board, destination, revision,
            access.toBuilder().trustAllDevices(trustAllDevices).build(), false, Optional.empty()));
    if (changed) {
      events.publishEvent(new ProblemSubscriptionChanged(board, Optional.empty()));
    }
    events.publishEvent(new DeliveryReady());
  }

  public void save(String board, Destination destination, Optional<UUID> revision,
      Access input, boolean clear) throws IOException {
    save(board, destination, revision, input, clear, Optional.empty());
  }

  public synchronized void save(String board, Destination destination, Optional<UUID> revision,
      Access input, boolean clear, Optional<UUID> bot) throws IOException {
    if (persist(board, destination, revision, input, clear, bot)) {
      events.publishEvent(new ProblemSubscriptionChanged(board, Optional.empty()));
    }
    events.publishEvent(new DeliveryReady());
  }

  public synchronized void validateDestination(String board, Destination destination,
      Optional<UUID> revision) throws IOException {
    final Destinations destinations = effective(board);
    checked(destinations, destination, revision);
    destinations.requireOwnSender(destination.id());
  }

  private Optional<DestinationDbo> checked(Destinations destinations, Destination destination,
      Optional<UUID> revision) {
    final Map<UUID, DestinationDbo> rows = destinations.rows();
    final Optional<DestinationDbo> saved = Optional.ofNullable(rows.get(destination.id()));
    if (!saved.map(destinations::revision).equals(revision)) {
      throw new IllegalArgumentException("Destination changed. Reopen notification settings.");
    }
    if (destination.name().isBlank() || destination.name().length() > 80
        || rows.values().stream().map(DestinationDbo::destination)
        .anyMatch(other -> !other.id().equals(destination.id())
            && other.name().equalsIgnoreCase(destination.name()))) {
      throw new InvalidSetting("name", "Use a unique destination name of 1 to 80 characters.");
    }
    return saved;
  }

  private boolean persist(String board, Destination destination, Optional<UUID> revision,
      Access input, boolean clear, Optional<UUID> selected) throws IOException {
    final Destinations destinations = effective(board, selected.isPresent());
    final Optional<DestinationDbo> saved = checked(destinations, destination, revision);
    final NotificationProvider provider = providers.get(destination.provider());
    if (provider == null) {
      throw new InvalidSetting("provider", "Choose an installed provider.");
    }
    final Optional<DestinationDbo> same = saved.filter(row -> !clear
        && row.destination().provider().equals(destination.provider()));
    final DestinationAccess access = DestinationAccess.merge(same, input, clear, selected);
    final Optional<DestinationDbo> retained = same.filter(access::sameRoute);
    final Optional<MatrixShareDbo> share = saved.flatMap(destinations::share);
    if (retained.isEmpty() || !access.stored().credential().isEmpty()) {
      destinations.requireOwnSender(destination.id());
    }
    if (share.isPresent()) {
      provider.validate(share.orElseThrow().resolve(access.stored()));
    } else {
      access.validate(destination, provider, destinations.bots(), clear);
    }
    final UUID route = retained.map(DestinationDbo::route).orElseGet(UUID::randomUUID);
    final UUID subscription = same.filter(row -> row.route().equals(route))
        .filter(row -> row.board().equals(board) && row.destination().enabled()
            && row.destination().events().boardProblem())
        .map(DestinationDbo::problemSubscription).orElseGet(UUID::randomUUID);
    final DestinationDbo row = new DestinationDbo(board, destination, route, UUID.randomUUID(),
        access.stored(), subscription, access.bot());
    if (row.matrixSession().isPresent() && sessions.list(board).stream()
        .noneMatch(session -> row.matrixSession().get().equals(session.id()))) {
      throw new InvalidSetting("matrixSession", "Choose a saved Matrix session on this board.");
    }
    repository.save(row);
    return destination.enabled() && destination.events().boardProblem()
        && saved.map(DestinationDbo::problemSubscription).filter(subscription::equals).isEmpty();
  }

  public synchronized void removeBot(String board, UUID id, UUID revision) throws IOException {
    final String names = list(board).stream()
        .filter(view -> view.botConnection().filter(id::equals).isPresent())
        .map(view -> view.destination().name()).collect(Collectors.joining(", "));
    if (!names.isEmpty()) {
      throw new IllegalArgumentException("Change or remove the destinations using this bot ("
          + names + ") first.");
    }
    bots.remove(board, id, revision);
  }

  public synchronized void removeMatrixSession(String board, UUID id, UUID revision)
      throws IOException {
    if (list(board).stream().anyMatch(view -> view.matrixSession().filter(id::equals).isPresent())) {
      throw new IllegalArgumentException("Change or remove destinations using this session first.");
    }
    sessions.remove(board, id, revision);
  }

  public synchronized void remove(String board, UUID id, UUID revision) throws IOException {
    final Destinations destinations = effective(board);
    final DestinationDbo row = destinations.rows().get(id);
    if (row == null || !board.equals(row.board()) || !revision.equals(destinations.revision(row))) {
      throw new IllegalArgumentException("Destination changed. Reopen notification settings.");
    }
    repository.remove(board, id);
    events.publishEvent(new DeliveryReady());
    if (!board.isEmpty()) {
      events.publishEvent(new ProblemSubscriptionChanged(board, Optional.of(id)));
    }
  }

  public record ProblemSubscriptionChanged(String board, Optional<UUID> removedOverride) {
  }

  private record Destinations(Map<UUID, DestinationDbo> rows, Set<UUID> defaults,
                              Map<UUID, BotConnectionDbo> bots, Map<UUID, MatrixShareDbo> shares) {
    Optional<MatrixShareDbo> share(DestinationDbo row) {
      return Optional.ofNullable(shares.get(row.destination().id()));
    }

    void requireOwnSender(UUID id) {
      if (shares.containsKey(id)) {
        throw new IllegalArgumentException("The shared Matrix sender and room are fixed.");
      }
    }

    UUID route(DestinationDbo row) {
      return share(row).map(share -> share.scope(row.route())).orElse(row.route());
    }

    Access access(DestinationDbo row) {
      return share(row).map(share -> share.resolve(row.access()))
          .or(() -> bot(row).map(bot -> row.access().toBuilder().credential(bot.token()).build()))
          .orElse(row.access());
    }

    Optional<BotConnectionDbo> bot(DestinationDbo row) {
      return row.botConnection().map(bots::get)
          .filter(bot -> bot.provider().equals(row.destination().provider()));
    }

    // A rotated token invalidates test results and wakes unavailable deliveries, preserving routes.
    UUID revision(DestinationDbo row) {
      final Optional<MatrixShareDbo> grant = share(row);
      if (grant.isPresent()) {
        return grant.orElseThrow().scope(row.revision());
      }
      return bot(row).map(bot -> UUID.nameUUIDFromBytes((row.revision() + "/" + bot.revision())
          .getBytes(StandardCharsets.UTF_8))).orElse(row.revision());
    }
  }

  public record View(Destination destination, UUID route, UUID revision, boolean inherited,
                     boolean overridesDefault, boolean hasAccess, UUID problemSubscription,
                     Optional<UUID> matrixSession, boolean trustAllDevices,
                     Optional<UUID> botConnection, Optional<String> sharedMatrixBoard) {
  }

  public record Target(Destination destination, UUID route, UUID revision, Access access,
                       Optional<NotificationProvider> provider) {
  }
}

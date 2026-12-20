package org.tubalabs.canai.app.notification.settings;

import java.io.IOException;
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

  NotificationSettings(DestinationRepository repository, List<NotificationProvider> providers,
      ApplicationEventPublisher events, MatrixSessions sessions) {
    this.repository = repository;
    this.events = events;
    this.sessions = sessions;
    this.providers = providers.stream().collect(Collectors.toUnmodifiableMap(
        NotificationProvider::id, Function.identity()));
  }

  public List<String> providers() {
    return providers.keySet().stream().sorted().toList();
  }

  private Destinations effective(String board) throws IOException {
    final Map<UUID, DestinationDbo> rows = new LinkedHashMap<>();
    repository.load("", rows);
    final Set<UUID> defaults = Set.copyOf(rows.keySet());
    if (!board.isEmpty()) {
      repository.load(board, rows);
    }
    return new Destinations(rows, defaults);
  }

  public synchronized List<View> list(String board) throws IOException {
    final Destinations destinations = effective(board);
    return destinations.rows().values().stream()
        .map(row -> new View(row.destination(), row.route(), row.revision(),
            !board.equals(row.board()), !row.board().isEmpty()
                && destinations.defaults().contains(row.destination().id()),
            !row.access().address().isBlank(), row.problemSubscription(), row.matrixSession(),
            row.access().trustAllDevices()))
        .sorted(Comparator.comparing(view -> view.destination().name(),
            String.CASE_INSENSITIVE_ORDER)).toList();
  }

  public synchronized Optional<Target> target(String board, UUID id) throws IOException {
    return Optional.ofNullable(effective(board).rows().get(id))
        .map(row -> new Target(row.destination(), row.route(), row.revision(), row.access(),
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
            access.toBuilder().trustAllDevices(trustAllDevices).build(), false));
    if (changed) {
      events.publishEvent(new ProblemSubscriptionChanged(board, Optional.empty()));
    }
  }

  public synchronized void save(String board, Destination destination, Optional<UUID> revision,
      Access input, boolean clear) throws IOException {
    if (persist(board, destination, revision, input, clear)) {
      events.publishEvent(new ProblemSubscriptionChanged(board, Optional.empty()));
    }
  }

  public synchronized void validateDestination(String board, Destination destination,
      Optional<UUID> revision) throws IOException {
    checked(board, destination, revision);
  }

  private Optional<DestinationDbo> checked(String board, Destination destination,
      Optional<UUID> revision) throws IOException {
    final Map<UUID, DestinationDbo> rows = effective(board).rows();
    final Optional<DestinationDbo> saved = Optional.ofNullable(rows.get(destination.id()));
    if (!saved.map(DestinationDbo::revision).equals(revision)) {
      throw new IllegalArgumentException("Destination changed. Reopen notification settings.");
    }
    if (destination.name().isBlank() || destination.name().length() > 80
        || rows.values().stream().map(DestinationDbo::destination)
        .anyMatch(other -> !other.id().equals(destination.id())
            && other.name().equalsIgnoreCase(destination.name()))) {
      throw new IllegalArgumentException("Use a unique destination name of 1 to 80 characters.");
    }
    return saved;
  }

  private boolean persist(String board, Destination destination, Optional<UUID> revision,
      Access input, boolean clear) throws IOException {
    final Optional<DestinationDbo> saved = checked(board, destination, revision);
    final NotificationProvider provider = providers.get(destination.provider());
    if (provider == null) {
      throw new IllegalArgumentException("Choose an installed provider.");
    }
    final Optional<DestinationDbo> same = saved.filter(row -> !clear
        && row.destination().provider().equals(destination.provider()));
    final Access previous = same.map(DestinationDbo::access).orElse(new Access("", ""));
    final Access access = input.toBuilder()
        .address(input.address().isBlank() ? previous.address() : input.address())
        .credential(input.credential().isBlank() ? previous.credential() : input.credential())
        .build();
    final boolean cleared = clear && access.address().isEmpty() && access.credential().isEmpty();
    if (cleared && destination.enabled() && provider.validationError(access).isPresent()) {
      throw new IllegalArgumentException("Disable notifications before clearing access.");
    }
    if (destination.enabled() || !cleared) {
      provider.validate(access);
    }
    final UUID route = same.filter(row -> previous.address().equals(access.address()))
        .map(DestinationDbo::route).orElseGet(UUID::randomUUID);
    final UUID subscription = same.filter(row -> row.route().equals(route))
        .filter(row -> row.board().equals(board) && row.destination().enabled()
            && row.destination().events().boardProblem())
        .map(DestinationDbo::problemSubscription).orElseGet(UUID::randomUUID);
    final DestinationDbo row = new DestinationDbo(board, destination, route, UUID.randomUUID(),
        access, subscription);
    if (row.matrixSession().isPresent() && sessions.list(board).stream()
        .noneMatch(session -> row.matrixSession().get().equals(session.id()))) {
      throw new IllegalArgumentException("Choose a saved Matrix session on this board.");
    }
    repository.save(row);
    return destination.enabled() && destination.events().boardProblem()
        && saved.map(DestinationDbo::problemSubscription).filter(subscription::equals).isEmpty();
  }

  public synchronized void removeMatrixSession(String board, UUID id, UUID revision)
      throws IOException {
    if (list(board).stream().anyMatch(view -> view.matrixSession().filter(id::equals).isPresent())) {
      throw new IllegalArgumentException("Change or remove destinations using this session first.");
    }
    sessions.remove(board, id, revision);
  }

  public synchronized void remove(String board, UUID id, UUID revision) throws IOException {
    final DestinationDbo row = effective(board).rows().get(id);
    if (row == null || !board.equals(row.board()) || !revision.equals(row.revision())) {
      throw new IllegalArgumentException("Destination changed. Reopen notification settings.");
    }
    repository.remove(board, id);
    if (!board.isEmpty()) {
      events.publishEvent(new ProblemSubscriptionChanged(board, Optional.of(id)));
    }
  }

  public record ProblemSubscriptionChanged(String board, Optional<UUID> removedOverride) {
  }

  private record Destinations(Map<UUID, DestinationDbo> rows, Set<UUID> defaults) {
  }

  public record View(Destination destination, UUID route, UUID revision, boolean inherited,
                     boolean overridesDefault, boolean hasAccess, UUID problemSubscription,
                     Optional<UUID> matrixSession, boolean trustAllDevices) {
  }

  public record Target(Destination destination, UUID route, UUID revision, Access access,
                       Optional<NotificationProvider> provider) {
  }
}

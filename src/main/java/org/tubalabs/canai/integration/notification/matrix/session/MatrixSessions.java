package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.integration.notification.NotificationProvider.Access;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

@Service
@RequiredArgsConstructor
public final class MatrixSessions {
  private static final List<ReentrantLock> LOCKS =
      Stream.generate(ReentrantLock::new).limit(64).toList();
  private final MatrixSessionRepository repository;

  public synchronized List<View> list(String board) throws IOException {
    return repository.list(board).stream()
        .map(row -> new View(row.id(), row.revision(), row.name(),
            row.trusted().values().stream().mapToInt(devices -> devices.size()).sum(),
            row.plainRooms().size()))
        .sorted(Comparator.comparing(View::name, String.CASE_INSENSITIVE_ORDER)).toList();
  }

  public MatrixReview review(MatrixRoute route) throws IOException {
    return review(route, false);
  }

  public MatrixReview review(MatrixRoute route, boolean trustAllDevices) throws IOException {
    final MatrixSessionDbo row = repository.load(route.board(), route.session());
    return repository.review(row, route.room(), trustAllDevices);
  }

  public synchronized void trust(MatrixRoute route, MatrixTrust decision) throws IOException {
    final ReentrantLock lock = editLock(route.session());
    try {
      final MatrixSessionDbo row = current(route.board(), route.session(), decision.revision());
      final MatrixReview review = repository.review(row, route.room(), false);
      repository.save(decision.apply(row, review), false);
    } finally {
      lock.unlock();
    }
  }

  /** Called under the destination settings lock, only after network checks have completed. */
  public synchronized boolean install(String board, MatrixConnection connection,
      MatrixConnection.Save save) throws IOException {
    final MatrixSessionDbo row = connection.profile();
    final ReentrantLock lock = editLock(row.id());
    try {
      final MatrixRoute route = new MatrixRoute(board, row.id(), connection.room());
      if (!board.equals(row.board())) {
        throw new IllegalArgumentException("Choose a Matrix session on this board.");
      }
      validate(connection);
      final boolean changed = publish(connection, route, save);
      connection.installed();
      return changed;
    } finally {
      lock.unlock();
    }
  }

  private void validate(MatrixConnection connection) throws IOException {
    final MatrixSessionDbo row = connection.profile();
    final List<MatrixSessionDbo> sessions = repository.list(row.board());
    if (connection.fresh()) {
      MatrixSessionInput.checkUnique(row, sessions);
    } else {
      current(row.board(), row.id(), row.revision());
    }
    if (connection.encrypted()) {
      return;
    }
    // A reconnect can select a new device. Check receipts from earlier devices as well.
    for (final MatrixSessionDbo saved : sessions) {
      if (MatrixSessionInput.sameServer(row, saved)
          && repository.rooms(saved).encrypted(connection.room())) {
        throw new IllegalArgumentException("Room previously encrypted. Check encryption state.");
      }
    }
  }

  private boolean publish(MatrixConnection connection, MatrixRoute route,
      MatrixConnection.Save save) throws IOException {
    final MatrixSessionDbo row = connection.profile();
    final MatrixSessionDbo permitted = connection.permitted();
    final boolean changed = !row.equals(permitted);
    if (connection.fresh() || changed) {
      repository.save(permitted, connection.fresh());
    }
    try {
      if (connection.encrypted()) {
        repository.rooms(row).remember(route.room());
      }
      return save.destination(route.access());
    } catch (final IOException | RuntimeException failure) {
      if (connection.fresh()) {
        repository.remove(row.board(), row.id());
      } else if (changed) {
        repository.save(row, false);
      }
      throw failure;
    }
  }

  public synchronized UUID create(String board, MatrixSessionInput input) throws IOException {
    final MatrixSessionDbo row = input.create(board);
    MatrixSessionInput.checkUnique(row, repository.list(board));
    repository.save(row, true);
    return row.id();
  }

  public synchronized void update(String board, UUID id, UUID revision, MatrixSessionInput input)
      throws IOException {
    final ReentrantLock lock = editLock(id);
    try {
      final MatrixSessionDbo row = input.update(current(board, id, revision));
      MatrixSessionInput.checkUnique(row, repository.list(board));
      repository.save(row, false);
    } finally {
      lock.unlock();
    }
  }

  public synchronized void remove(String board, UUID id, UUID revision) throws IOException {
    final ReentrantLock lock = editLock(id);
    try {
      current(board, id, revision);
      repository.remove(board, id);
    } finally {
      lock.unlock();
    }
  }

  private MatrixSessionDbo current(String board, UUID id, UUID revision) throws IOException {
    final MatrixSessionDbo saved = repository.load(board, id);
    if (!saved.revision().equals(revision)) {
      throw new IllegalArgumentException("Session changed. Reopen Matrix sessions.");
    }
    return saved;
  }

  public <T> T encrypted(Access access, MatrixDeviceStorage.ClientOperation<T> operation)
      throws IOException {
    final Optional<MatrixRoute> route = MatrixRoute.parse(access);
    final MatrixDeviceStorage devices = repository.devices();
    if (route.isEmpty()) {
      return devices.encrypted(Optional.empty(), MatrixAddress.parse(access), operation);
    }
    return use(route.get(), (root, address) ->
        devices.encrypted(Optional.of(root), address, operation));
  }

  /** Hold the device lock until the client has closed the SDK store, across all rooms. */
  public <T> T use(MatrixRoute route, Operation<T> send) throws IOException {
    final ReentrantLock lock = lock(route.session());
    lock.lock();
    try {
      final MatrixSessionDbo row = repository.load(route.board(), route.session());
      final MatrixAddress address = new MatrixAddress(row.homeserver(), row.sender(),
          row.device(), route.room());
      return send.apply(repository.checkedStore(row), address);
    } finally {
      lock.unlock();
    }
  }

  private ReentrantLock editLock(UUID id) {
    final ReentrantLock lock = lock(id);
    if (lock.isHeldByCurrentThread() || !lock.tryLock()) {
      throw new IllegalArgumentException("Matrix device busy. Retry after the current check "
          + "or delivery finishes.");
    }
    return lock;
  }

  private ReentrantLock lock(UUID id) {
    return LOCKS.get(Math.floorMod(id.hashCode(), LOCKS.size()));
  }

  @FunctionalInterface
  public interface Operation<T> {
    T apply(Path root, MatrixAddress address) throws IOException;
  }

  public record View(UUID id, UUID revision, String name, int devices, int rooms) {
  }
}

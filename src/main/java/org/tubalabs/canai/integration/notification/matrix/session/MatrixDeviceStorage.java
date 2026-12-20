package org.tubalabs.canai.integration.notification.matrix.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.trixnity.DeviceTokenRejected;
import org.tubalabs.canai.integration.notification.matrix.trixnity.RateLimited;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityStore;

@Component
@RequiredArgsConstructor
public final class MatrixDeviceStorage {
  // Also serialize aliases of a manual device file on case-insensitive volumes.
  private static final List<ReentrantLock> LOCKS =
      Stream.generate(ReentrantLock::new).limit(128).toList();
  private final CanaiRuntimeDirectory runtime;
  private final ObjectMapper json;

  public <T> T legacy(Optional<Path> session, MatrixAddress address, Supplier<T> operation)
      throws IOException {
    return locked(session, address, device -> {
      device.requireLegacy();
      return operation.get();
    });
  }

  <T> T encrypted(Optional<Path> session, MatrixAddress address, ClientOperation<T> operation)
      throws IOException {
    return locked(session, address, device -> guarded(device,
        profile -> operation.apply(profile, profile.checkpoint())));
  }

  /** Choose the protocol once under the device lock. Never fall back after an SDK failure. */
  public <T> T exchange(Optional<Path> session, MatrixAddress address, Supplier<T> legacy,
      RoomOperation<T> operation) throws IOException {
    return locked(session, address, device -> {
      if (device.legacy()) {
        device.requireLegacy();
        device.synchronizeProtection();
        try {
          return legacy.get();
        } finally {
          device.synchronizeProtection();
        }
      }
      device.prepare();
      return guarded(device, operation);
    });
  }

  private <T> T guarded(MatrixDeviceFiles device, RoomOperation<T> operation) throws IOException {
    try {
      return operation.apply(device.profile());
    } catch (final MatrixDeviceException rejected) {
      throw rejected;
    } catch (final DeviceTokenRejected rejected) {
      throw new MatrixDeviceException(DeliveryFeedback.AUTH);
    } catch (final RateLimited limit) {
      throw new MatrixDeviceException(DeliveryFeedback.LIMIT, limit.getUntil());
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new MatrixDeviceException(DeliveryFeedback.NETWORK);
    } catch (final Exception | LinkageError unavailable) {
      // Neither driver errors nor HTTP failures can safely cross the device boundary.
      device.checkDelay();
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
  }

  private <T> T locked(Optional<Path> session, MatrixAddress address, Action<T> action)
      throws IOException {
    final int hash = address.device().toLowerCase(Locale.ROOT).hashCode();
    final ReentrantLock lock = LOCKS.get(Math.floorMod(hash, LOCKS.size()));
    if (lock.isHeldByCurrentThread()) {
      throw new MatrixDeviceException(DeliveryFeedback.MATRIX_STORAGE);
    }
    lock.lock();
    try {
      final MatrixStorage storage = new MatrixStorage(runtime.path(), false);
      return action.apply(new MatrixDeviceFiles(storage, json, session, address));
    } finally {
      lock.unlock();
    }
  }

  @FunctionalInterface
  public interface RoomOperation<T> {
    T apply(MatrixDeviceProfile profile) throws Exception;
  }

  @FunctionalInterface
  public interface ClientOperation<T> {
    T apply(MatrixDeviceProfile profile, TrixnityStore store) throws Exception;
  }

  @FunctionalInterface
  private interface Action<T> {
    T apply(MatrixDeviceFiles device) throws IOException;
  }
}

package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

/** Bind a Canai submission to its endpoint across retries and delivery journal recovery. */
public final class MatrixTransaction {
  private final MatrixPrivateFiles files;
  private final Path path;
  private final String scope;
  private final Optional<MatrixTransactionDbo> previous;

  MatrixTransaction(MatrixPrivateFiles files, Path path, Path priorAttempt, MatrixAddress address,
      String parent) throws IOException {
    this.files = files;
    this.path = path;
    scope = MatrixStoreCipher.digest(String.join("\n", address.homeserver(), address.sender(),
        address.device(), address.room(), parent).getBytes(UTF_8));
    if (files.exists(path)) {
      final MatrixTransactionDbo saved = files.load(path, MatrixTransactionDbo.class);
      if (!scope.equals(saved.scope()) || saved.type() == null || saved.event() == null) {
        throw new MatrixDeviceException(DeliveryFeedback.ROOM);
      }
      previous = Optional.of(saved);
    } else if (files.exists(priorAttempt)) {
      final String type = files.load(priorAttempt, String.class);
      previous = Optional.of(new MatrixTransactionDbo(scope, type, ""));
    } else {
      previous = Optional.empty();
    }
  }

  public Optional<String> type() {
    return previous.map(MatrixTransactionDbo::type);
  }

  public Optional<String> event() {
    return previous.map(MatrixTransactionDbo::event).filter(value -> !value.isEmpty());
  }

  public void begin(String type) throws IOException {
    final MatrixTransactionDbo attempt = new MatrixTransactionDbo(scope, type, "");
    synchronized (MatrixTransaction.class) {
      if (!files.exists(path)) {
        files.save(path, attempt);
      } else if (!attempt.equals(files.load(path, MatrixTransactionDbo.class))) {
        throw new MatrixDeviceException(DeliveryFeedback.ROOM);
      }
    }
  }

  public void declined() throws IOException {
    // A later refusal says nothing about the outcome of an earlier PUT.
    if (previous.isEmpty()) {
      Files.delete(path);
    }
  }

  public void confirm(String event) throws IOException {
    final MatrixTransactionDbo row = files.load(path, MatrixTransactionDbo.class);
    files.save(path, row.toBuilder().event(event).build());
  }
}

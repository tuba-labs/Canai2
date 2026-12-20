package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Optional;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityStore;

/** A crash before the pointer moves leaves the old transaction readable, never a partial write. */
final class MatrixCheckpoint implements TrixnityStore {
  private final MatrixPrivateFiles files;
  private final Path state;
  private final Path receipt;
  private final Path binding;
  private final String owner;
  private final String salt;
  private final MatrixStoreCipher cipher;
  private Optional<MatrixIdentityDbo> current;

  MatrixCheckpoint(MatrixPrivateFiles files, Path state, Path receipt, Path binding, String owner,
      String passphrase) throws IOException, GeneralSecurityException {
    this.files = files;
    this.state = state;
    this.receipt = receipt;
    this.binding = binding;
    this.owner = owner;
    current = files.exists(receipt)
        ? Optional.of(files.load(receipt, MatrixIdentityDbo.class)) : Optional.empty();
    if (current.isPresent()) {
      final MatrixIdentityDbo row = current.get();
      if (row.version() != 1 || !owner.equals(row.owner()) || row.slot() < 0 || row.slot() > 1) {
        throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
      }
    } else if (files.exists(slot(0)) || files.exists(slot(1))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    salt = current.map(MatrixIdentityDbo::salt).orElseGet(MatrixStoreCipher::salt);
    cipher = new MatrixStoreCipher(passphrase, salt, owner);
  }

  @Override
  public byte[] load() {
    if (current.isEmpty()) {
      return null;
    }
    final MatrixIdentityDbo row = current.get();
    try {
      final byte[] bytes = files.read(slot(row.slot()));
      if (row.digest().equals(MatrixStoreCipher.digest(bytes))) {
        return cipher.open(bytes);
      }
    } catch (final GeneralSecurityException | IOException invalid) {
      // No SDK initialization after a failed read.
    }
    throw new IllegalStateException("Matrix checkpoint unavailable.");
  }

  @Override
  public void verify(String signing, String identity) {
    if (current.isPresent() && (!signing.equals(current.get().signing())
        || !identity.equals(current.get().identity()))) {
      throw new IllegalStateException("Matrix identity changed.");
    }
  }

  @Override
  public void commit(byte[] data, String signing, String identity) {
    verify(signing, identity);
    final int next = current.map(row -> 1 - row.slot()).orElse(0);
    try {
      final byte[] encrypted = cipher.seal(data);
      final MatrixIdentityDbo row = new MatrixIdentityDbo(1, owner, signing, identity,
          salt, next, MatrixStoreCipher.digest(encrypted));
      files.publish(slot(next), encrypted);
      if (current.isEmpty()) {
        files.save(binding, owner);
      }
      files.save(receipt, row);
      current = Optional.of(row);
    } catch (final IOException | GeneralSecurityException failure) {
      throw new IllegalStateException("Matrix checkpoint failed.");
    }
  }

  private Path slot(int index) {
    return state.resolve("trixnity-" + index);
  }

  @Override
  public synchronized void rateLimit(long until) {
    final Path path = state.resolve("retryAt");
    try {
      if (!files.exists(path) || until > files.load(path, Long.class)) {
        files.save(path, until);
      }
    } catch (final IOException failure) {
      throw new IllegalStateException("Matrix rate limit unavailable.");
    }
  }
}

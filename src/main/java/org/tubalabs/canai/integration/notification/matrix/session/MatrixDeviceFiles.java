package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

/** Room and token never select a store. */
final class MatrixDeviceFiles {
  private final MatrixStorage storage;
  private final MatrixPrivateFiles files;
  private final MatrixAddress address;
  private final Path root;
  private final Path state;
  private final Path receipt;
  private final Path binding;
  private final String owner;
  private final MatrixManualDbo profile;

  MatrixDeviceFiles(MatrixStorage storage, ObjectMapper json, Optional<Path> session,
      MatrixAddress address) throws IOException {
    this.storage = storage;
    this.files = new MatrixPrivateFiles(storage, json);
    this.address = address;
    root = session.orElse(storage.root());
    storage.requireDirectory(root);
    profile = session.isPresent() ? managed() : manual();
    state = storage.child(root.resolve("state-" + address.device()), false);
    storage.checkedTree(state);
    final String key = deviceKey(address);
    owner = key + "/" + storage.root().relativize(root).toString().replace('\\', '/');
    final Path identities = storage.child(storage.root().resolve("identities"), false);
    receipt = identities.resolve(key + ".json");
    final String suffix = session.isPresent() ? "" : "-" + address.device();
    binding = root.resolve("trixnity-device" + suffix);
    validate();
    checkIdentity(root.resolve("identity" + suffix));
  }

  private MatrixManualDbo managed() throws IOException {
    final MatrixSessionDbo row = files.load(root.resolve("session.json"), MatrixSessionDbo.class);
    if (row.board() == null || row.id() == null || row.revision() == null
        || !root.equals(storage.root().resolve("managed/board-" + row.board())
            .resolve(row.id().toString()))) {
      throw new MatrixDeviceException(DeliveryFeedback.MATRIX_STORAGE);
    }
    return new MatrixManualDbo(row.homeserver(), row.sender(), row.device(), row.accessToken(),
        row.passphrase(), row.trusted(), row.plainRooms());
  }

  private MatrixManualDbo manual() throws IOException {
    return files.load(root.resolve("device-" + address.device() + ".json"), MatrixManualDbo.class);
  }

  private void validate() throws IOException {
    final List<String> expected = List.of(address.homeserver(), address.sender(), address.device());
    final Path saved = state.resolve("owner");
    if (!address.homeserver().equals(profile.homeserver())
        || !address.sender().equals(profile.sender()) || !address.device().equals(profile.device())
        || profile.accessToken() == null || !profile.accessToken().matches("[!-~]+")
        || files.exists(saved)
            && !expected.equals(Arrays.asList(files.load(saved, String[].class)))) {
      throw new MatrixDeviceException(DeliveryFeedback.AUTH);
    }
    checkDelay();
  }

  void checkDelay() throws IOException {
    final Path retry = state.resolve("retryAt");
    if (files.exists(retry)) {
      final long until = files.load(retry, Long.class);
      if (until > System.currentTimeMillis()) {
        throw new MatrixDeviceException(DeliveryFeedback.LIMIT, until);
      }
    }
  }

  private static String deviceKey(MatrixAddress address) {
    final URI uri = URI.create(address.homeserver());
    final String key = uri.getHost().toLowerCase(Locale.ROOT) + ":"
        + (uri.getPort() == -1 ? 443 : uri.getPort()) + uri.getPath() + "\n"
        + address.sender() + "\n" + address.device();
    return MatrixStoreCipher.digest(key.getBytes(UTF_8));
  }

  MatrixCheckpoint checkpoint() throws IOException, GeneralSecurityException {
    if (profile.passphrase() == null || profile.passphrase().length() < 24) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    synchronized (MatrixDeviceFiles.class) {
      storage.child(receipt.getParent(), true);
    }
    return new MatrixCheckpoint(files, state, receipt, binding, owner, profile.passphrase());
  }

  void prepare() throws IOException {
    storage.child(state, true);
    if (!files.exists(state.resolve("owner"))) {
      files.save(state.resolve("owner"),
          List.of(address.homeserver(), address.sender(), address.device()));
    }
  }

  MatrixDeviceProfile profile() {
    return new MatrixDeviceProfile(address, profile, rooms(), this, files, state);
  }

  MatrixTransaction transaction(UUID id, String parent) throws IOException {
    final Path directory;
    synchronized (MatrixDeviceFiles.class) {
      directory = storage.child(storage.root().resolve("transactions"), true);
    }
    return new MatrixTransaction(files, directory.resolve(id + ".json"),
        state.resolve("attempt-" + id), address, parent);
  }

  private MatrixRoomState rooms() {
    return new MatrixRoomState(storage, root, address.device(), address.homeserver());
  }

  // An existing identity or inventory without a matching checkpoint is never a new device.
  private void checkIdentity(Path pin) throws IOException {
    final boolean bound = files.exists(binding);
    if (files.exists(receipt) != bound || bound && (!files.exists(state.resolve("owner"))
        || !owner.equals(files.load(binding, String.class)))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    if (files.exists(pin) || files.exists(state.resolve("identity"))
        || files.exists(state.resolve("since"))
        || !Files.notExists(state.resolve("crypto"), NOFOLLOW_LINKS)
        || !bound && hasUnboundState()) {
      rooms().preserveProtection(address.room());
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
  }

  private boolean hasUnboundState() throws IOException {
    return storage.entries(state).stream().map(path -> path.getFileName().toString())
        .anyMatch(name -> name.startsWith("devices-") || name.startsWith("trixnity-"));
  }
}

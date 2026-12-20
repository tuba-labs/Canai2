package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

/** Layout shared by the device helper and the JVM adapter. Room and token never select a store. */
final class MatrixDeviceFiles {
  private final MatrixStorage storage;
  private final MatrixPrivateFiles files;
  private final MatrixAddress address;
  private final Path root;
  private final Path state;
  private final Path receipt;
  private final Path binding;
  private final MatrixLegacyState rust;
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
    rust = new MatrixLegacyState(files, state, root.resolve("identity" + suffix));
    validate();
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
    if (legacy() || profile.passphrase() == null || profile.passphrase().length() < 24) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    final boolean bound = files.exists(binding);
    if (files.exists(receipt) != bound || bound && (!files.exists(state.resolve("owner"))
        || !owner.equals(files.load(binding, String.class)))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    prepare();
    synchronized (MatrixDeviceFiles.class) {
      storage.child(receipt.getParent(), true);
    }
    return new MatrixCheckpoint(files, state, receipt, binding, owner, profile.passphrase());
  }

  void prepare() throws IOException {
    if ((files.exists(binding) || files.exists(receipt)) && !files.exists(state.resolve("owner"))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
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

  void synchronizeProtection() throws IOException {
    final MatrixRoomState rooms = rooms();
    if (rooms.encrypted(address.room())) {
      rooms.remember(address.room());
    }
  }

  boolean legacy() throws IOException {
    return rust.present() || !files.exists(receipt) && storage.entries(state).stream()
        .anyMatch(path -> path.getFileName().toString().startsWith("devices-"));
  }

  void requireLegacy() throws IOException {
    if (files.exists(binding) || files.exists(receipt) || files.exists(state.resolve("trixnity-0"))
        || files.exists(state.resolve("trixnity-1"))) {
      throw new MatrixDeviceException(DeliveryFeedback.ENCRYPTION);
    }
    if (legacy()) {
      rust.check();
    }
  }
}

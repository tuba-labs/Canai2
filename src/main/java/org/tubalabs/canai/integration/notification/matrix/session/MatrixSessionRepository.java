package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;

@Repository
@RequiredArgsConstructor
final class MatrixSessionRepository {
  private static final String PROFILE = "session.json";
  private final CanaiRuntimeDirectory runtime;
  private final ObjectMapper json;

  MatrixDeviceStorage devices() {
    return new MatrixDeviceStorage(runtime, json);
  }

  synchronized Path prepare(String board) throws IOException {
    return new MatrixDirectory(runtime.path(), board, true).matrixRoot();
  }

  MatrixRoomState rooms(MatrixSessionDbo row) throws IOException {
    return new MatrixDirectory(runtime.path(), row.board(), false).rooms(row);
  }

  MatrixReview review(MatrixSessionDbo row, String room, boolean trustAllDevices)
      throws IOException {
    final MatrixRoomState state = rooms(row);
    final boolean encrypted = state.encrypted(room);
    final Path path = state.inventory(room);
    if (Files.notExists(path, NOFOLLOW_LINKS)) {
      return MatrixReview.from(row, room, encrypted, trustAllDevices, Optional.empty());
    }
    try (final InputStream input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
      final MatrixInventoryDbo data = json.readValue(input, MatrixInventoryDbo.class);
      if (data == null || data.identity() == null || data.devices() == null
          || !data.identity().matches("[A-Za-z0-9+/]{43}") || data.checked() <= 0) {
        throw new IOException("Invalid Matrix device list.");
      }
      for (final MatrixInventoryDbo.Key key : data.devices()) {
        if (key == null || key.account() == null || key.device() == null
            || key.fingerprint() == null || !key.account().matches("@[^:\\s]+:\\S+")
            || !key.fingerprint().isEmpty() && !key.fingerprint().matches("[A-Za-z0-9+/]{43}")
            || key.account().equals(row.sender()) && key.device().equals(row.device())) {
          throw new IOException("Invalid Matrix device key.");
        }
      }
      return MatrixReview.from(row, room, encrypted, trustAllDevices, Optional.of(data));
    } catch (final JsonProcessingException invalid) {
      throw new IOException("Invalid Matrix device list.");
    }
  }

  List<MatrixSessionDbo> list(String board) throws IOException {
    final MatrixDirectory directory = new MatrixDirectory(runtime.path(), board, false);
    final List<MatrixSessionDbo> sessions = new ArrayList<>();
    for (final Path path : directory.entries()) {
      try {
        final UUID id = MatrixRoute.identifier(path.getFileName().toString());
        sessions.add(read(directory, board, id));
      } catch (final IllegalArgumentException malformed) {
        throw new IOException("Unexpected Matrix session directory.", malformed);
      }
    }
    return sessions;
  }

  MatrixSessionDbo load(String board, UUID id) throws IOException {
    return read(new MatrixDirectory(runtime.path(), board, false), board, id);
  }

  private MatrixSessionDbo read(MatrixDirectory directory, String board, UUID id)
      throws IOException {
    final Path profile = directory.session(id, false).resolve(PROFILE);
    directory.checkFile(profile);
    try (final InputStream input = Files.newInputStream(profile, NOFOLLOW_LINKS)) {
      final MatrixSessionDbo row = json.readValue(input, MatrixSessionDbo.class);
      if (row == null || !board.equals(row.board()) || !id.equals(row.id())
          || row.revision() == null || row.device() == null || row.homeserver() == null
          || row.sender() == null || row.accessToken() == null || row.accessToken().isBlank()
          || row.passphrase() == null || row.passphrase().length() < 24 || row.trusted() == null
          || row.plainRooms() == null || row.name() == null || row.trusted().containsValue(null)
          || row.name().contains(row.accessToken()) || row.name().contains(row.passphrase())) {
        throw new IOException("Invalid Matrix session.");
      }
      try {
        MatrixAddress.requireDevice(row.homeserver(), row.sender(), row.device());
        return row;
      } catch (final IllegalArgumentException invalid) {
        throw new IOException("Invalid Matrix device.", invalid);
      }
    } catch (final JsonProcessingException invalid) {
      // Jackson may quote the private value that failed conversion.
      throw new IOException("Invalid private Matrix profile.");
    }
  }

  Path checkedStore(MatrixSessionDbo row) throws IOException {
    final MatrixDirectory directory = new MatrixDirectory(runtime.path(), row.board(), false);
    final Path root = directory.session(row.id(), false);
    directory.checkedTree(root);
    return root;
  }

  void save(MatrixSessionDbo row, boolean create) throws IOException {
    final MatrixDirectory directory = new MatrixDirectory(runtime.path(), row.board(), create);
    final Path root = directory.session(row.id(), create);
    try {
      if (!create) {
        directory.checkedTree(root);
      }
      final Path temp = Files.createTempFile(root, ".session-", ".tmp");
      try {
        directory.checkFile(temp);
        Files.write(temp, json.writeValueAsBytes(row), NOFOLLOW_LINKS);
        Files.move(temp, root.resolve(PROFILE), ATOMIC_MOVE, REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(temp);
      }
    } catch (final IOException failure) {
      if (create) {
        Files.delete(root);
      }
      throw failure;
    }
  }

  void remove(String board, UUID id) throws IOException {
    final MatrixDirectory directory = new MatrixDirectory(runtime.path(), board, false);
    for (final Path path : directory.checkedTree(directory.session(id, false))) {
      Files.delete(path);
    }
  }
}

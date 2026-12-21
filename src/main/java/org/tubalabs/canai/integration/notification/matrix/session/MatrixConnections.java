package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Credentials;
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Reply;

@Service
@RequiredArgsConstructor
public final class MatrixConnections {
  private final MatrixSessionRepository repository;
  private final MatrixLogin login;

  public MatrixConnection signIn(String board, String name, String homeserver, String sender,
      String password, String device, String token, String room, boolean allowPlain)
      throws IOException {
    final boolean passwordLogin = !password.isEmpty();
    if (passwordLogin && (!device.isEmpty() || !token.isEmpty() || name.contains(password))) {
      throw new IllegalArgumentException("Use one sign-in method and a public destination name.");
    }
    final String id = passwordLogin ? "CANAI_" + UUID.randomUUID() : device;
    final MatrixSessionInput input = new MatrixSessionInput(label(board, name), homeserver,
        sender, id, token, "", false, "", false);
    MatrixAddress.requireDevice(input.homeserver(), input.sender(), input.device());
    MatrixAddress.requireRoom(room);
    if (!passwordLogin && input.token().isEmpty()) {
      throw new IllegalArgumentException("Enter the sender password or a dedicated access token.");
    }
    final Reply result = check(board, new Credentials(input.homeserver(), input.sender(),
        input.device(), password, input.token(), room, allowPlain));
    final Optional<Runnable> retire = passwordLogin
        ? Optional.of(() -> login.retire(input.homeserver(), result.accessToken()))
        : Optional.empty();
    try {
      final MatrixSessionInput verified = passwordLogin
          ? new MatrixSessionInput(input.name(), input.homeserver(), input.sender(), input.device(),
              result.accessToken(), "", false, "", false) : input;
      return new MatrixConnection(verified.create(board), room, encrypted(result, allowPlain),
          true, retire);
    } catch (final RuntimeException failure) {
      retire.ifPresent(Runnable::run);
      throw failure;
    }
  }

  private String label(String board, String name) throws IOException {
    if (repository.list(board).stream().noneMatch(row -> row.name().equalsIgnoreCase(name))) {
      return name;
    }
    return name.substring(0, Math.min(70, name.length())) + " · " + UUID.randomUUID()
        .toString().substring(0, 6);
  }

  public MatrixConnection reuse(MatrixRoute route, boolean allowPlain) throws IOException {
    final MatrixSessionDbo row = repository.load(route.board(), route.session());
    final boolean permitted = allowPlain || row.plainRooms().contains(route.room());
    final Reply result = check(route.board(), new Credentials(row.homeserver(), row.sender(),
        row.device(), "", row.accessToken(), route.room(), permitted));
    return new MatrixConnection(row, route.room(), encrypted(result, permitted), false,
        Optional.empty());
  }

  public void verifyToken(String board, MatrixSessionInput input) throws IOException {
    verify(input.create(board));
  }

  public void verifyReplacement(String board, UUID id, MatrixSessionInput input) throws IOException {
    if (!input.token().isEmpty()) {
      verify(input.update(repository.load(board, id)));
    }
  }

  private void verify(MatrixSessionDbo row) throws IOException {
    check(row.board(), new Credentials(row.homeserver(), row.sender(), row.device(), "",
        row.accessToken(), "", false));
  }

  private Reply check(String board, Credentials credentials) throws IOException {
    repository.prepare(board);
    final Reply reply = login.check(credentials);
    reply.requireSuccess();
    return reply;
  }

  private static boolean encrypted(Reply reply, boolean allowed) {
    if (reply.code().equals("ENCRYPTED")) {
      return true;
    }
    if (!reply.code().equals("PLAIN") || !allowed) {
      throw new IllegalArgumentException("Could not confirm Matrix room encryption.");
    }
    return false;
  }
}

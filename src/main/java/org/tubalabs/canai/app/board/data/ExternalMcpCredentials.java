package org.tubalabs.canai.app.board.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardLookup;

/** Only verifiers for independently issued, read-only credentials cross the local JMX link. */
final class ExternalMcpCredentials {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final Map<String, Grant> grants = new ConcurrentHashMap<>();

  void register(String token, BoardBaseDbo board, Instant expiry) throws IOException {
    grants.values().removeIf(Grant::expired);
    final String hash = digest(token.getBytes(StandardCharsets.UTF_8));
    grants.put(hash, new Grant(hash, board.id(), registration(board),
        expiry.toEpochMilli()));
  }

  Optional<Scope> authorize(String token, String id, BoardLookup boards) throws IOException {
    final Grant grant = grants.get(digest(token.getBytes(StandardCharsets.UTF_8)));
    if (grant == null || grant.expired() || !grant.id().equals(id)) {
      return Optional.empty();
    }
    final Optional<BoardBaseDbo> board = boards.find(id);
    if (board.isEmpty() || !registration(board.get()).equals(grant.board())) {
      return Optional.empty();
    }
    return Optional.of(new Scope(board.get(), Optional.empty(),
        Instant.ofEpochMilli(grant.expiry()), Origin.INDEPENDENT, Optional.empty()));
  }

  String exportGrants() throws IOException {
    grants.values().removeIf(Grant::expired);
    return grants.isEmpty() ? ""
        : Base64.getEncoder().encodeToString(JSON.writeValueAsBytes(grants.values()));
  }

  void importGrants(String encoded) throws IOException {
    for (final Grant grant : JSON.readValue(Base64.getDecoder().decode(encoded), Grant[].class)) {
      if (!grant.expired()) {
        grants.put(grant.hash(), grant);
      }
    }
  }

  static String registration(BoardBaseDbo board) throws IOException {
    return digest(JSON.writeValueAsBytes(board));
  }

  private static String digest(byte[] value) {
    try {
      return Base64.getUrlEncoder().withoutPadding().encodeToString(
          MessageDigest.getInstance("SHA-256").digest(value));
    } catch (final NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private record Grant(String hash, String id, String board, long expiry) {
    boolean expired() {
      return expiry <= System.currentTimeMillis();
    }
  }
}

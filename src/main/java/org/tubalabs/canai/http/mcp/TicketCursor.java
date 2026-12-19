package org.tubalabs.canai.http.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;

/** The digest detects stale continuations. Board access always comes from the connection. */
record TicketCursor(String board, TicketTool tool, TicketArguments args, JsonMapper mapper) {
  TicketId searchPosition(String supplied) {
    try {
      final TicketId id = new TicketId(position(supplied));
      if (encode(id.value(), "").equals(supplied)) {
        return id;
      }
    } catch (final IllegalArgumentException e) {
      throw new InvalidCursor();
    }
    throw new InvalidCursor();
  }

  int offset(String supplied, String json) {
    final String position = position(supplied);
    if (!position.matches("[1-9][0-9]{0,8}")) {
      throw new InvalidCursor();
    }
    final int start = Integer.parseInt(position);
    if (!encode(position, json).equals(supplied) || start >= json.length()) {
      throw new TicketOptimisticLockingException("Evidence changed.");
    }
    return start;
  }

  private static String position(String supplied) {
    if (!supplied.matches("[A-Z0-9-]+\\.[A-Za-z0-9_-]{43}")) {
      throw new InvalidCursor();
    }
    return supplied.substring(0, supplied.indexOf('.'));
  }

  String encode(String position, String snapshot) {
    try {
      final MessageDigest digest = MessageDigest.getInstance("SHA-256");
      digest.update(mapper.writeValueAsBytes(List.of(board, tool, args.id(), args.filter(),
          args.limit(), position)));
      return position + "." + Base64.getUrlEncoder().withoutPadding()
          .encodeToString(digest.digest(snapshot.getBytes(UTF_8)));
    } catch (final NoSuchAlgorithmException | JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  static final class InvalidCursor extends RuntimeException {
  }
}

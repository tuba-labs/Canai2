package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketId;

/** Session IDs and form tokens stay in the servlet container. */
final class TicketDraftSession {
  private final Map<Key, TicketRewriteDraft> rewrites = new HashMap<>();
  private final Map<Key, ReleaseCandidateDraft> releases = new HashMap<>();

  static TicketDraftSession get(HttpSession session) {
    return (TicketDraftSession) session.getAttribute(TicketDraftSession.class.getName());
  }

  void attach(HttpSession session) {
    session.setAttribute(TicketDraftSession.class.getName(), this);
  }

  synchronized TicketRewriteDraft rewrite(String board, UUID key, Supplier<TicketId> id) {
    return rewrites.computeIfAbsent(new Key(board, key),
        ignored -> new TicketRewriteDraft(id.get()));
  }

  synchronized void restore(Key key, TicketRewriteDraft draft) {
    rewrites.put(key, draft);
  }

  synchronized void release(String board, ReleaseCandidateDraft draft) {
    releases.put(new Key(board, draft.key()), draft);
  }

  synchronized Optional<ReleaseCandidateDraft> release(String board, UUID key) {
    return Optional.ofNullable(releases.get(new Key(board, key)));
  }

  synchronized Map<Key, TicketRewriteDraft> rewrites() {
    return Map.copyOf(rewrites);
  }

  synchronized Map<Key, ReleaseCandidateDraft> releases() {
    return Map.copyOf(releases);
  }

  record Key(String board, UUID id) {
  }
}

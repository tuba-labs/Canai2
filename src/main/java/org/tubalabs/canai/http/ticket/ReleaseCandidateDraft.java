package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketId;

/** Keeps the branch and proposed ticket ID shown when the user opened the form. */
@RequiredArgsConstructor
@Getter
@Accessors(fluent = true)
final class ReleaseCandidateDraft {
  private final UUID key;
  private final TicketId candidateId;
  private final Instant openedAt;
  private final String sourceBranch;
  @Getter(AccessLevel.NONE)
  private TicketId registered;

  static ReleaseCandidateDraft open(HttpSession session, String board, TicketId candidateId,
      Instant openedAt, String sourceBranch) {
    final ReleaseCandidateDraft draft = new ReleaseCandidateDraft(UUID.randomUUID(), candidateId,
        openedAt, sourceBranch);
    session.setAttribute(attribute(board, draft.key()), draft);
    return draft;
  }

  static ReleaseCandidateDraft require(HttpSession session, String board, UUID key) {
    if (session.getAttribute(attribute(board, key)) instanceof ReleaseCandidateDraft draft) {
      return draft;
    }
    throw new ResponseStatusException(HttpStatus.CONFLICT, "Reopen the Release Candidate form.");
  }

  String suggestedTag() {
    return ReleaseCandidate.suggestTag(openedAt, candidateId);
  }

  synchronized TicketId register(Supplier<TicketId> save) {
    if (registered == null) {
      registered = save.get();
    }
    return registered;
  }

  private static String attribute(String board, UUID key) {
    return ReleaseCandidateDraft.class.getName() + "." + board + "." + key;
  }
}

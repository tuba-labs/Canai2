package org.tubalabs.canai.board.ticket.comments;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Builder(toBuilder = true)
public record TicketCommentDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    @NonNull String userId,
    @NonNull String content,
    @NonNull OffsetDateTime created,
    @NonNull TicketStatus status,
    @NonNull Optional<TicketSubState> substate,
    Optional<AuthorType> authorType,
    Optional<Steering> steering) implements TicketChild {

  public TicketCommentDbo {
    authorType = Objects.requireNonNullElse(authorType, Optional.empty());
    steering = Objects.requireNonNullElse(steering, Optional.empty());
    TicketFields.user(userId);
    TicketFields.state(status, substate);
  }

  public record Steering(UUID exchange, PromptType stage, Optional<Integer> subtask) {
    public String label() {
      final String name = switch (stage) {
        case DESIGN -> "Design";
        case TEST_FEATURE -> "Test feature";
        default -> "Implementation";
      };
      return name + subtask.map(item -> " · Subtask " + item).orElse("");
    }
  }

  public boolean assistant() {
    return authorType.orElse(null) == AuthorType.AI;
  }

  public enum AuthorType {
    HUMAN, AI, SYSTEM
  }
}

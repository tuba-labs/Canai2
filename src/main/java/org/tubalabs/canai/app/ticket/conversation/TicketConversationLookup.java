package org.tubalabs.canai.app.ticket.conversation;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.prompts.TicketExchangeOrigins;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

/** Resolves a specific saved question or failure without starting or resuming a harness. */
@Service
@RequiredArgsConstructor
public final class TicketConversationLookup {
  private final BoardTicketManager tickets;
  private final TicketSessionStore sessions;
  private final BoardPromptManager prompts;

  public Optional<Origin> forQuestion(BoardBaseDbo board, TicketId ticket, UUID round,
      UUID question) throws IOException {
    return lookup(board, ticket, new TicketBlocker(Kind.INTERVIEW, round), Optional.of(question));
  }

  public Optional<Origin> forBlocker(BoardBaseDbo board, TicketId ticket, TicketBlocker blocker)
      throws IOException {
    return lookup(board, ticket, blocker, Optional.empty());
  }

  private Optional<Origin> lookup(BoardBaseDbo board, TicketId ticket, TicketBlocker blocker,
      Optional<UUID> question) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    return exchange(store, ticket, blocker, question).map(exchange ->
        new Origin(board.id(), exchange.request(), sessions.verified(board.id(), exchange)));
  }

  /** Resolve the exchange alongside the blocker's other evidence under the same ticket lock. */
  public Optional<TicketPromptExchange> exchange(TicketGitRepoStorage store, TicketId ticket,
      TicketBlocker blocker, Optional<UUID> question) {
    try {
      return store.readConsistently(ticket, () -> resolve(store, ticket, blocker, question));
    } catch (final NoSuchElementException | TicketDataException | InvalidPromptReplyException e) {
      // A deleted ticket or inconsistent evidence cannot identify a conversation.
      return Optional.empty();
    }
  }

  private Optional<TicketPromptExchange> resolve(TicketGitRepoStorage store, TicketId ticket,
      TicketBlocker blocker, Optional<UUID> question) {
    final TicketExchangeOrigins origins = new TicketExchangeOrigins(store.prompts());
    if (blocker.kind() != Kind.INTERVIEW) {
      return origins.failure(ticket, blocker);
    }
    final UUID round = blocker.reference();
    return store.input().find(ticket, round).flatMap(origins::interview).filter(exchange -> {
      final List<TicketInputQuestionDbo> items = store.inputQuestions().list(ticket, round);
      if (question.isPresent() && items.stream().map(TicketInputQuestionDbo::id)
          .noneMatch(question.orElseThrow()::equals)) {
        return false;
      }
      final UUID id = exchange.request().id();
      final TicketPromptRequestDbo request = store.prompts().find(ticket, id).orElseThrow();
      final String response = store.promptResponses().find(ticket, id).orElseThrow().message();
      final List<InputQuestion> definitions = items.stream()
          .map(TicketInputQuestionDbo::definition).toList();
      return prompts.validateSaved(request, response) instanceof PromptReply.Questions reply
          && reply.questions().equals(definitions);
    });
  }

  /** The saved exchange can still be identified when no compatible local thread is available. */
  public record Origin(String boardId, TicketPromptExchange.Request request,
                       Optional<UUID> threadId) {
  }
}

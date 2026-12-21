package org.tubalabs.canai.board.prompts;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

/** Holds the editor's exchanges until the registration transaction publishes them. */
@RequiredArgsConstructor
public final class TicketRewriteDraft {
  @Getter
  @Accessors(fluent = true)
  private final TicketId candidate;
  private final Map<UUID, TicketPromptAttempt> attempts = new LinkedHashMap<>();
  private TicketId registered;

  public static TicketRewriteDraft restore(TicketId candidate, Optional<TicketId> registered,
      List<TicketPromptAttempt> history) {
    final TicketRewriteDraft draft = new TicketRewriteDraft(candidate);
    draft.registered = registered.orElse(null);
    for (final TicketPromptAttempt attempt : history) {
      draft.attempts.put(attempt.request().id(), attempt);
    }
    return draft;
  }

  public synchronized Optional<TicketId> registered() {
    return Optional.ofNullable(registered);
  }

  public synchronized List<TicketPromptAttempt> history() {
    return List.copyOf(attempts.values());
  }

  public synchronized TicketPromptRequestDbo begin(RenderedPrompt prompt, EngineChoice engine) {
    if (registered != null) {
      throw new TicketOptimisticLockingException("This draft has already been registered.");
    }
    final TicketPromptRequestDbo request = new TicketPromptRequestDbo(candidate, UUID.randomUUID(),
        prompt.type(), prompt.text(), engine, OffsetDateTime.now(ZoneOffset.UTC),
        prompt.contextRevision());
    attempts.put(request.id(), new TicketPromptAttempt(request, Optional.empty()));
    return request;
  }

  /** Returns a response for the ticket repository if registration finished during execution. */
  public synchronized Optional<TicketPromptResponseDbo> finish(TicketPromptResponseDbo response) {
    if (registered != null) {
      return Optional.of(response.toBuilder().ticketId(registered).build());
    }
    final TicketPromptAttempt attempt = attempts.get(response.id());
    if (attempt == null || attempt.response().isPresent()) {
      throw new IllegalStateException("Unexpected draft rewrite response.");
    }
    attempts.put(response.id(), attempt.toBuilder().response(Optional.of(response)).build());
    return Optional.empty();
  }

  public synchronized TicketId register(Function<List<TicketPromptAttempt>, TicketId> save) {
    if (registered == null) {
      registered = save.apply(List.copyOf(attempts.values()));
      attempts.clear();
    }
    return registered;
  }
}

package org.tubalabs.canai.app.ticket.conversation;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Board history can be imported or edited. Only a local invocation can establish ownership. */
@Service
@Slf4j
public final class TicketSessionStore {
  private static final UUID NIL = new UUID(0, 0);
  private final Path directory;
  private final YAMLMapper yaml;

  public TicketSessionStore(CanaiRuntimeDirectory runtime,
      @Qualifier("yamlMapper") YAMLMapper yaml) {
    directory = runtime.path().resolve("ticket-sessions");
    this.yaml = yaml;
  }

  public void record(String board, TicketPromptRequestDbo request, HarnessResult result) {
    if (!codex(request.requestedEngine(), result.usedEngine())) {
      return;
    }
    result.threadId().filter(id -> !NIL.equals(id)).ifPresent(id -> {
      try {
        claim(new TicketSessionDbo(id, board, request.ticketId(), request.id(), request.type()));
      } catch (final FileAlreadyExistsException duplicate) {
        log.warn("Conversation storage path already in use for exchange {}", request.id());
      } catch (final IOException e) {
        // Optional context must never prevent recording or validating the workflow response.
        log.warn("Cannot save conversation ownership for exchange {}", request.id(), e);
      }
    });
  }

  public Optional<UUID> verified(String board, TicketPromptExchange exchange) {
    final TicketPromptExchange.Request request = exchange.request();
    try {
      return exchange.response().filter(TicketPromptExchange.Response::successfullyCalled)
          .filter(reply -> codex(request.requestedEngine(), reply.usedEngine()))
          .flatMap(TicketPromptExchange.Response::sessionId).map(TicketFields::uuid)
          .filter(id -> owns(new TicketSessionDbo(id, board, request.ticketId(), request.id(),
              request.type())));
    } catch (final IllegalArgumentException invalid) {
      return Optional.empty();
    }
  }

  public boolean ownsAdvice(String board, AdviceTopic topic, UUID id) {
    return owns(new TicketSessionDbo(id, board, topic.ticket(), topic.conversation(board),
        PromptType.ADVICE));
  }

  public void claimAdvice(String board, AdviceTopic topic, UUID id) {
    try {
      claim(new TicketSessionDbo(id, board, topic.ticket(), topic.conversation(board),
          PromptType.ADVICE));
    } catch (final FileAlreadyExistsException duplicate) {
      throw new AgentException("The advice thread is already in use.", duplicate);
    } catch (final IOException unavailable) {
      // Deliver the answer. A follow-up without local proof will use a fresh conversation.
      log.warn("Cannot save advice ownership for ticket {}", topic.ticket(), unavailable);
    }
  }

  private void claim(TicketSessionDbo session) throws IOException {
    Files.createDirectories(directory);
    Files.write(file(session.threadId()), yaml.writeValueAsBytes(session),
        StandardOpenOption.CREATE_NEW);
  }

  private boolean owns(TicketSessionDbo expected) {
    final Path path = file(expected.threadId());
    try {
      return !NIL.equals(expected.threadId())
          && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
          && expected.equals(yaml.readValue(Files.readAllBytes(path), TicketSessionDbo.class));
    } catch (final IOException unavailable) {
      return false;
    }
  }

  private Path file(UUID id) {
    return directory.resolve(id + ".yml");
  }

  private static boolean codex(EngineChoice requested, Optional<EngineChoice> used) {
    return "codex".equals(requested.harness())
        && used.map(EngineChoice::harness).map("codex"::equals).orElse(true);
  }
}

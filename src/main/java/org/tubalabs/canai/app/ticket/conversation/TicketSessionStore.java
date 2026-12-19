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
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessResult;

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
    final UUID thread = result.threadId().orElse(NIL);
    if (thread.equals(NIL) || !codex(request.requestedEngine(), result.usedEngine())) {
      return;
    }
    final TicketSessionDbo session = new TicketSessionDbo(thread, board, request.ticketId(),
        request.id(), request.type());
    try {
      Files.createDirectories(directory);
      Files.write(file(thread), yaml.writeValueAsBytes(session), StandardOpenOption.CREATE_NEW);
    } catch (final FileAlreadyExistsException e) {
      log.warn("Conversation storage path already in use for exchange {}", request.id());
    } catch (final IOException e) {
      // Optional context must never interrupt recording or validating the workflow reply.
      log.warn("Cannot save conversation ownership for exchange {}", request.id(), e);
    }
  }

  Optional<UUID> verified(String board, TicketPromptExchange exchange) {
    final TicketPromptExchange.Request request = exchange.request();
    return exchange.response().filter(TicketPromptExchange.Response::successfullyCalled)
        .filter(reply -> codex(request.requestedEngine(), reply.usedEngine()))
        .flatMap(TicketPromptExchange.Response::sessionId)
        .flatMap(id -> verify(id, board, request));
  }

  private Optional<UUID> verify(String id, String board, TicketPromptExchange.Request request) {
    try {
      final UUID thread = TicketFields.uuid(id);
      final Path file = file(thread);
      if (thread.equals(NIL) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
        return Optional.empty();
      }
      final TicketSessionDbo expected = new TicketSessionDbo(thread, board, request.ticketId(),
          request.id(), request.type());
      final TicketSessionDbo saved = yaml.readValue(Files.readAllBytes(file),
          TicketSessionDbo.class);
      return expected.equals(saved) ? Optional.of(thread) : Optional.empty();
    } catch (final IllegalArgumentException | IOException e) {
      return Optional.empty();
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

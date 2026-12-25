package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.prompts.TicketPublicationDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@RequiredArgsConstructor
public final class FilePromptRequests implements TicketPromptService {
  private final TicketRecordStore board;
  private final ChildRecords<TicketPromptRequestDbo> records;
  private final FilePromptResponses responses;
  private final FilePromptDiagnostics diagnostics;
  private final ChildRecords<TicketInvalidReplyDbo> invalidReplies;
  private final ChildRecords<TicketWorkFailureDbo> workFailures;
  private final ChildRecords<TicketPublicationDbo> publications;

  @Override
  public TicketPromptRequestDbo create(TicketId ticket, PromptType type, EngineChoice engine,
      String message, Optional<String> contextRevision) {
    return records.create(ticket, () -> new TicketPromptRequestDbo(ticket, UUID.randomUUID(), type,
        message, engine, board.now(), contextRevision));
  }

  @Override
  public Optional<TicketPromptRequestDbo> find(TicketId ticket, UUID exchange) {
    return records.find(ticket, exchange);
  }

  @Override
  public Optional<TicketPromptExchange> exchange(TicketId ticket, UUID exchange) {
    return board.readAt(ticket, dir -> {
      final Path path = records.directory(dir, exchange);
      return board.read(path, () -> board.files().directory(path)
          ? Optional.of(exchange(ticket, path)) : Optional.empty());
    });
  }

  public void stageInitial(TicketWrite write, TicketId id, List<TicketPromptAttempt> attempts)
      throws IOException {
    for (final TicketPromptAttempt attempt : attempts) {
      records.stage(write, attempt.request().toBuilder().ticketId(id).build(), Optional.empty());
      if (attempt.response().isPresent()) {
        responses.stageInitial(write, attempt.request().requestedEngine(),
            attempt.response().orElseThrow().toBuilder().ticketId(id).build());
      }
    }
  }

  public void stageInvalid(TicketWrite write, TicketInvalidReplyDbo failure,
      TicketDiagnosticDbo diagnostic) throws IOException {
    invalidReplies.stage(write, failure, Optional.empty());
    diagnostics.stage(write, failure.ticketId(), failure.id(), diagnostic);
  }

  public OffsetDateTime nextTime(TicketId ticket) {
    final OffsetDateTime now = board.now();
    final List<TicketPromptExchange> history = history(ticket);
    if (history.isEmpty()) {
      return now;
    }
    final OffsetDateTime previous = history.getLast().request().timestamp();
    return now.isAfter(previous) ? now : previous.plusNanos(1);
  }

  @Override
  public List<TicketPromptExchange> history(TicketId ticket) {
    return board.readAt(ticket, dir -> history(ticket, dir));
  }

  @Override
  public Optional<TicketDiagnosticDbo> diagnostic(TicketId ticket, UUID exchange) {
    return diagnostics.find(ticket, exchange)
        .or(() -> publications.find(ticket, exchange).map(TicketPublicationDbo::diagnostic));
  }

  @Override
  public void recordInvalidReply(TicketInvalidReplyDbo failure,
      Optional<TicketDiagnosticDbo> diagnostic) {
    board.at(failure.ticketId(), dir -> {
      final TicketMetadata metadata = board.metadata(dir);
      if (metadata.version() != failure.ticketVersion()
          || latestForStep(metadata, dir).filter(exchange -> exchange.request().id()
              .equals(failure.id()) && exchange.response()
              .filter(TicketPromptExchange.Response::successfullyCalled).isPresent()).isEmpty()) {
        throw new TicketOptimisticLockingException("This workflow reply is no longer current.");
      }
      final Optional<TicketInvalidReplyDbo> previous = invalidReply(failure.ticketId(),
          records.directory(dir, failure.id()));
      if (previous.isPresent() && !previous.orElseThrow().equals(failure)) {
        throw new IllegalStateException("This reply already has a recorded validation failure.");
      }
      return diagnostics.update(dir, invalidReplies, failure, previous, failure.id(), diagnostic,
          previous.isEmpty());
    });
  }

  @Override
  public Optional<TicketInvalidReplyDbo> currentInvalidReply(TicketId ticket) {
    return board.readAt(ticket, dir -> {
      final TicketMetadata metadata = board.metadata(dir);
      return latestForStep(metadata, dir)
          .flatMap(exchange -> invalidReply(ticket,
              records.directory(dir, exchange.request().id())))
          .filter(failure -> failure.ticketVersion() == metadata.version()
              || (metadata.ready() && failure.ticketVersion() == metadata.version() - 1));
    });
  }

  @Override
  public Optional<TicketInvalidReplyDbo> invalidReply(TicketId ticket, UUID exchange) {
    return board.readAt(ticket, dir -> invalidReply(ticket, records.directory(dir, exchange)));
  }

  @Override
  public Optional<TicketPromptExchange> currentExecutionFailure(TicketId ticket) {
    return board.readAt(ticket, dir -> latestForStep(board.metadata(dir), dir)
        .filter(exchange -> exchange.request().correctionOf().isEmpty()
            || invalidReply(ticket, exchange.request().id()).isEmpty())
        .filter(exchange -> exchange.response().filter(reply -> !reply.successfullyCalled()
            && !reply.paused())
            .isPresent() || workFailure(ticket, exchange.request().id()).isPresent()));
  }

  @Override
  public Optional<TicketWorkFailureDbo> workFailure(TicketId ticket, UUID exchange) {
    return board.readAt(ticket, dir -> {
      final Path path = workFailures.directory(dir, exchange);
      return board.read(path, () -> board.files().regular(path.resolve(
          workFailures.document().metadata())) ? Optional.of(workFailures.read(ticket, path))
              : publications.find(ticket, exchange).map(TicketPublicationDbo::failure));
    });
  }

  public void recordWorkFailure(TicketWorkFailureDbo failure,
      Optional<TicketDiagnosticDbo> diagnostic) {
    board.at(failure.ticketId(), dir -> {
      final Path exchange = records.directory(dir, failure.id());
      board.read(exchange, () -> records.metadata(failure.ticketId(), exchange,
          TicketPromptExchange.Request.class));
      final Optional<TicketWorkFailureDbo> previous = workFailure(failure.ticketId(), failure.id());
      return diagnostics.update(dir, workFailures, failure, previous, failure.id(), diagnostic,
          previous.isEmpty());
    });
  }

  public void stageWorkFailure(TicketWrite write, TicketWorkFailureDbo failure,
      Optional<TicketDiagnosticDbo> diagnostic) throws IOException {
    workFailures.stage(write, failure, Optional.empty());
    if (diagnostic.isPresent()) {
      diagnostics.stage(write, failure.ticketId(), failure.id(), diagnostic.orElseThrow());
    }
  }

  private Optional<TicketInvalidReplyDbo> invalidReply(TicketId ticket, Path path) {
    return board.read(path, () -> board.files().regular(path.resolve(invalidReplies.document()
        .metadata())) ? Optional.of(invalidReplies.read(ticket, path)) : Optional.empty());
  }

  public Optional<TicketPromptExchange> latestForStep(TicketId ticket) {
    return board.readAt(ticket, dir -> latestForStep(board.metadata(dir), dir));
  }

  private Optional<TicketPromptExchange> latestForStep(TicketMetadata metadata, Path dir) {
    if (metadata.status() != TicketStatus.RUNNING || metadata.ticketSubState().isEmpty()) {
      return Optional.empty();
    }
    final TicketSubState step = metadata.ticketSubState().orElseThrow();
    return stepHistory(history(metadata.id(), dir), step).findFirst();
  }

  /** A reviewed merge can be queued after its transition, even on a fixed clock. */
  public static Stream<TicketPromptExchange> stepHistory(List<TicketPromptExchange> history,
      TicketSubState step) {
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    return history.reversed().stream()
        .takeWhile(exchange -> step != steps.MERGING
            || !matchesStep(exchange.request().type(), steps.IMPLEMENTING))
        .filter(exchange -> matchesStep(exchange.request().type(), step));
  }

  public static boolean matchesStep(PromptType type, TicketSubState step) {
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    return switch (type) {
      case CODE_HEALTH -> step == steps.CODE_HEALTH;
      case DREAMING -> step == steps.DREAMING;
      case YOLO_PLAN -> step == steps.YOLO_PLAN;
      case YOLO_EXECUTE -> step == steps.YOLO_EXECUTE;
      case MAINTENANCE_PLAN -> step == steps.MAINTENANCE_PLAN;
      case MAINTENANCE_EXECUTE -> step == steps.MAINTENANCE_EXECUTE;
      case MAINTENANCE_VERIFY -> step == steps.MAINTENANCE_VERIFY;
      case DESIGN -> step == steps.DESIGNING;
      case TEST_FEATURE, IMPLEMENTATION, IMPLEMENTATION_RESUME -> step == steps.IMPLEMENTING;
      case MERGE, MERGE_RESUME -> step == steps.MERGING;
      case REVERT, REVERT_RESUME -> step == steps.REVERTING;
      case RELEASE_CANDIDATE -> step == steps.RELEASING;
      case CANCEL -> step == steps.CANCELING;
      default -> false;
    };
  }

  private List<TicketPromptExchange> history(TicketId ticket, Path dir) {
    final Comparator<TicketPromptExchange> order = Comparator
        .comparing((TicketPromptExchange item) -> item.request().timestamp().toInstant())
        .thenComparing(item -> item.request().id());
    final Path folder = dir.resolve(records.document().folder());
    final List<TicketPromptExchange> exchanges = board.rows(folder, path -> exchange(ticket, path));
    return exchanges.stream().sorted(order).toList();
  }

  private TicketPromptExchange exchange(TicketId ticket, Path path) throws IOException {
    final TicketPromptExchange.Request request = records.metadata(ticket, path,
        TicketPromptExchange.Request.class);
    return new TicketPromptExchange(request, responses.metadata(ticket, path));
  }
}

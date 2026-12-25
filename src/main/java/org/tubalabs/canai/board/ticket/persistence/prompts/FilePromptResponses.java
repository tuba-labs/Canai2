package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.history.TicketActivityDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

public final class FilePromptResponses implements TicketPromptResponseService {
  private final TicketRecordStore board;
  private final FilePromptDiagnostics diagnostics;
  private final ChildRecords<TicketPromptRequestDbo> requests;
  private final ChildRecords<TicketPromptResponseDbo> records;
  private final Pricing pricing;
  private final ChildRecords<TicketInvalidReplyDbo> invalidReplies;
  private final ChildRecords<TicketActivityDbo> activities;

  public FilePromptResponses(TicketRecordStore board, ChildRecords<TicketPromptRequestDbo> requests,
      TicketDocument<TicketPromptResponseDbo> document, FilePromptDiagnostics diagnostics,
      Pricing pricing, ChildRecords<TicketActivityDbo> activities,
      ChildRecords<TicketInvalidReplyDbo> invalidReplies) {
    this.invalidReplies = invalidReplies;
    this.activities = activities;
    this.pricing = pricing;
    this.diagnostics = diagnostics;
    this.board = board;
    this.requests = requests;
    records = new ChildRecords<>(board, document);
  }

  @Override
  public TicketPromptResponseDbo priced(EngineChoice requested, TicketPromptResponseDbo response) {
    if (response.pricing().isPresent() || response.tokenUse().isEmpty()) {
      return response;
    }
    return response.toBuilder().pricing(pricing.estimate(requested, response.usedEngine(),
        response.tokenUse().orElseThrow())).build();
  }

  @Override
  public void record(TicketPromptResponseDbo response, Optional<TicketDiagnosticDbo> diagnostic,
      List<ActivityInterval> intervals) {
    if (diagnostic.isPresent() && response.successfullyCalled()) {
      throw new IllegalArgumentException("Successful harness responses cannot record a failure.");
    }
    board.at(response.ticketId(), dir -> {
      final Path path = records.directory(dir, response.id());
      if (!board.files().directory(path)) {
        throw new NoSuchElementException("Unknown prompt exchange " + response.id());
      }
      final TicketPromptExchange.Request request = board.read(path, () ->
          requests.metadata(response.ticketId(), path, TicketPromptExchange.Request.class));
      if (board.read(path, () -> present(path))) {
        throw new IllegalStateException("This exchange already has a response.");
      }
      final TicketMetadata ticket = board.metadata(dir);
      final boolean blocked = !response.successfullyCalled() && !response.paused()
          && request.type() != PromptType.CANCEL
          && ticket.ticketSubState().filter(step -> FilePromptRequests.matchesStep(request.type(),
              step)).isPresent();
      final boolean interrupted = blocked && request.correctionOf().isPresent();
      final boolean measured = !intervals.isEmpty() && WorkStage.counts(request.type());
      final Optional<FilePromptDiagnostics.Evidence> evidence =
          !interrupted && !measured && !response.paused()
          ? Optional.empty() : Optional.of(write -> {
            if (response.paused()) {
              board.timeLog().stage(write, ticket.id(), ticket.version(), board.now(),
                  Phase.PAUSED);
            }
            if (interrupted) {
              invalidReplies.stage(write, new TicketInvalidReplyDbo(ticket.id(), request.id(),
                  ticket.version(), response.message()), Optional.empty());
            }
            if (measured) {
              stageActivities(write, request, ticket.responseVersion() + 1,
                  response.timing().orElseThrow(), intervals);
            }
          });
      return diagnostics.update(dir, records, priced(request.requestedEngine(), response),
          Optional.empty(), response.id(), diagnostic, blocked, evidence);
    });
  }

  private void stageActivities(TicketWrite write, TicketPromptExchange.Request request,
      int iteration, RunTiming timing, List<ActivityInterval> intervals) throws IOException {
    if (!new RunMeasurement(timing, intervals).complete()) {
      throw new IllegalArgumentException("Activity time differs from agent work.");
    }
    for (final ActivityInterval interval : intervals) {
      activities.stage(write, new TicketActivityDbo(request.ticketId(), UUID.randomUUID(),
          iteration, WorkStage.of(request.type()), request.id(), interval), Optional.empty());
    }
  }

  @Override
  public Optional<TicketPromptResponseDbo> find(TicketId ticket, UUID exchange) {
    return board.readAt(ticket, dir -> {
      final Path path = records.directory(dir, exchange);
      return board.read(path, () -> {
        if (!board.files().directory(path)) {
          return Optional.empty();
        }
        requests.metadata(ticket, path, TicketPromptExchange.Request.class);
        return present(path) ? Optional.of(records.read(ticket, path)) : Optional.empty();
      });
    });
  }

  public void stageInitial(TicketWrite write, EngineChoice requested,
      TicketPromptResponseDbo response)
      throws IOException {
    records.stage(write, priced(requested, response), Optional.empty());
  }

  Optional<TicketPromptExchange.Response> metadata(TicketId ticket, Path path) throws IOException {
    return present(path) ? Optional.of(records.metadata(ticket, path,
        TicketPromptExchange.Response.class)) : Optional.empty();
  }

  private boolean present(Path path) throws IOException {
    final TicketDocument<TicketPromptResponseDbo> document = records.document();
    final boolean metadata = board.files().regular(path.resolve(document.metadata()));
    if (metadata != board.files().regular(path.resolve(document.content().get("message")))) {
      throw new IOException("Incomplete prompt response.");
    }
    return metadata;
  }
}

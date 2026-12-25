package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.agent.AgentObservation;
import org.tubalabs.canai.app.agent.SteeringChannel;
import org.tubalabs.canai.app.agent.SteeringChannel.Message;
import org.tubalabs.canai.app.agent.SteeringChannel.Post;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.AuthorType;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.Steering;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskSummary;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;

@Slf4j
final class TicketConversation {
  private final TicketExecution execution;
  private final TicketMetadata ticket;
  private final Steering target;
  private final Optional<SubtaskSummary> subtasks;
  private final SteeringFiles files;
  private final SteeringChannel channel = new SteeringChannel(this::save);
  private final ConcurrentMap<UUID, CompletableFuture<Delivery>> pending = new ConcurrentHashMap<>();
  private volatile AgentObservation remote;
  private volatile boolean closed;

  TicketConversation(TicketExecution execution, TicketPromptRequestDbo request, TicketRunFiles run,
      BoardPromptManager prompts) {
    this.execution = execution;
    ticket = execution.store().metadata(execution.id());
    final Optional<SubtaskProgressDbo> state = ticket.type() == TicketType.SEQUENTIAL
        && request.type().integratesTesting()
        ? Optional.of(execution.store().subtasks().progress(ticket.id())) : Optional.empty();
    target = new Steering(request.id(), request.type(), state.map(SubtaskProgressDbo::item));
    subtasks = state.map(SubtaskSummary::new);
    files = new SteeringFiles(run.runtime().path(),
        run.directory(execution.board(), request).resolve("steering"), prompts);
  }

  SteeringChannel channel() {
    return channel;
  }

  Steering target() {
    return target;
  }

  Optional<SubtaskSummary> subtasks() {
    return subtasks;
  }

  void started(HarnessRun run) {
    if (run instanceof AgentObservation managed) {
      remote = managed;
    }
    run.completion().whenComplete((result, failure) -> close());
  }

  boolean listening() {
    return !closed && (remote == null ? channel.listening() : remote.listening());
  }

  void close() {
    closed = true;
    channel.close();
    pending.values().forEach(receipt -> receipt.complete(Delivery.UNCONFIRMED));
  }

  Delivery send(UUID submission, String user, String text, List<TicketAttachmentUpload> uploads)
      throws IOException {
    if (!listening()) {
      return Delivery.REJECTED;
    }
    final CompletableFuture<Delivery> saved = new CompletableFuture<>();
    if (pending.putIfAbsent(submission, saved) != null) {
      return Delivery.UNCONFIRMED;
    }
    try {
      if (execution.store().comments().find(ticket.id(), submission).isPresent()) {
        return Delivery.UNCONFIRMED;
      }
      final Post post = files.prepare(execution, submission, user, text, uploads);
      if (!listening() || !execution.owned(() ->
          execution.store().metadata(ticket.id()).version() == ticket.version())) {
        return Delivery.REJECTED;
      }
      final Delivery delivery = remote == null ? channel.send(post).join() : remote.steer(post);
      return delivery == Delivery.ACCEPTED
          ? saved.completeOnTimeout(Delivery.UNCONFIRMED, 10, TimeUnit.SECONDS).join() : delivery;
    } finally {
      pending.remove(submission, saved);
    }
  }

  void save(Message message) {
    final TicketCommentDbo comment = new TicketCommentDbo(ticket.id(), message.id(), message.user(),
        message.text(), message.created(), ticket.status(), ticket.ticketSubState(),
        Optional.of(message.assistant() ? AuthorType.AI : AuthorType.HUMAN), Optional.of(target));
    try {
      execution.owned(() -> {
        execution.store().comments().recordSteering(comment, message.files().stream()
            .map(file -> files.upload(message.id(), file)).toList());
        return null;
      });
      Optional.ofNullable(pending.get(message.id())).ifPresent(saved ->
          saved.complete(Delivery.ACCEPTED));
    } catch (final RuntimeException failure) {
      log.error("Could not save steering message {} for {}", message.id(), ticket.id(), failure);
      Optional.ofNullable(pending.get(message.id())).ifPresent(saved ->
          saved.complete(Delivery.UNCONFIRMED));
      if (remote != null) {
        throw failure;
      }
    }
  }
}

package org.tubalabs.canai.app.ticket.execution;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.maintenance.MaintenanceOperation;
import org.tubalabs.canai.app.maintenance.MaintenanceTarget;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval.Permit;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Local authorization lives in the registration, outside both synchronized checkouts. */
@Slf4j
record MaintenancePermits(TicketGitRepoStorage store) {
  private Path path(TicketId id) {
    return store.checkout().resolveSibling(".maintenance-approvals").resolve(id.value() + ".yml");
  }

  void save(Path source, Permit permit) {
    final TicketInputQuestionDbo question = permit.question();
    final MaintenanceOperation operation = permit.operation();
    final Path file = path(question.ticketId());
    try {
      final RepositoryFiles files = new RepositoryFiles(store.checkout().getParent());
      files.createDirectories(file.getParent());
      final MaintenancePermitDbo saved = new MaintenancePermitDbo(question.ticketId(),
          permit.plan(), question.roundId(), question.id(), operation.scope(),
          operation.target().toString(), operation.fingerprint(), permit.expires(),
          binding(source, permit));
      files.writeText(file, new String(TicketYaml.bytes(saved), UTF_8));
    } catch (final IOException failure) {
      throw new TicketStorageException("Could not save local maintenance approval.", failure);
    }
  }

  Optional<Permit> consume(Path source, TicketDbo ticket) {
    final Path file = path(ticket.id());
    final Path claimed = file.resolveSibling(UUID.randomUUID() + ".claimed");
    try {
      final RepositoryFiles files = new RepositoryFiles(store.checkout().getParent());
      files.requireFile(file);
      // Claim before reading. A second process or a crash must never replay an attempt.
      Files.move(file, claimed, ATOMIC_MOVE);
      try {
        return Optional.of(read(files, claimed, source, ticket));
      } finally {
        Files.deleteIfExists(claimed);
      }
    } catch (final NoSuchFileException missing) {
      return Optional.empty();
    } catch (final IOException | IllegalArgumentException | ApprovalUnavailable failure) {
      log.warn("Cannot use local maintenance approval for {}", ticket.id(), failure);
      return Optional.empty();
    }
  }

  Permit pending(Path source, TicketDbo queued) {
    try {
      return read(new RepositoryFiles(store.checkout().getParent()), path(queued.id()),
          source, queued);
    } catch (final NoSuchFileException missing) {
      throw new ApprovalUnavailable("No local approval on this server.", missing);
    } catch (final IOException | IllegalArgumentException failure) {
      throw new ApprovalUnavailable("Local approval is unreadable or damaged.", failure);
    }
  }

  private Permit read(RepositoryFiles files, Path file, Path source, TicketDbo ticket)
      throws IOException {
    final MaintenancePermitDbo saved = TicketYaml.read(files, file, MaintenancePermitDbo.class);
    final TicketInputQuestionDbo question = store.inputQuestions()
        .find(ticket.id(), saved.round(), saved.question()).orElseThrow(() ->
            new ApprovalUnavailable("Reviewed question is missing."));
    final MaintenanceOperation operation = new MaintenanceOperation(saved.scope(),
        Path.of(saved.target()), saved.fingerprint());
    final Permit permit = new Permit(ticket, saved.plan(), question, operation, saved.expires());
    if (!saved.ticketId().equals(ticket.id()) || !saved.binding().equals(binding(source, permit))) {
      throw new ApprovalUnavailable("Local approval no longer matches this ticket or checkout.");
    }
    return permit;
  }

  void discard(TicketId id) {
    try {
      final RepositoryFiles files = new RepositoryFiles(store.checkout().getParent());
      if (files.regular(path(id))) {
        Files.deleteIfExists(path(id));
      }
    } catch (final IOException failure) {
      throw new TicketStorageException("Could not remove local maintenance approval.", failure);
    }
  }

  private String binding(Path source, Permit permit) throws IOException {
    return MaintenanceTarget.digest(TicketYaml.bytes(List.of(store.checkout().toString(),
        source.toString(), permit)));
  }
}

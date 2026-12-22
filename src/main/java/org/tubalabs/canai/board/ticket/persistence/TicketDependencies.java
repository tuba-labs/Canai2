package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDependencyDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

/** Board scheduling monitor. Acquire before release and individual ticket locks. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TicketDependencies {
  private final TicketBoard board;
  private final TicketFiles files;
  private final ChildRecords<TicketDependencyDbo> links;
  private final PromotionBatches batches;

  public List<TicketId> list(TicketId owner) {
    return links.requireAll(owner).stream().map(TicketDependencyDbo::prerequisite)
        .sorted(Comparator.comparing(TicketId::value)).toList();
  }

  public Optional<List<TicketId>> acceptedParents(TicketId id) {
    final Path receipt = files.acceptance(id);
    return board.read(receipt, () -> {
      if (!files.directory(receipt) || files.occupied(files.privateTickets().resolve(id.value()))
          || files.occupied(board.writes().privateWork().resolve(id.value()))) {
        return Optional.empty();
      }
      return Optional.of(files.entries(receipt).stream()
          .map(path -> new TicketId(path.getFileName().toString())).toList());
    });
  }

  void reportInvalid(TicketId id, IllegalArgumentException error) {
    board.at(id, dir -> board.problems.invalid(dir.resolve(links.document().folder()),
        error.getMessage(), error));
  }

  public synchronized void validate(TicketId owner, List<TicketId> targets) {
    validate(owner, targets, Optional.empty());
  }

  void validate(TicketId owner, List<TicketId> targets, Optional<UUID> batch) {
    validate(new ArrayList<>(List.of(owner)), targets, batch);
  }

  public synchronized void validateNew(List<TicketId> targets) {
    validate(new ArrayList<>(), targets, Optional.empty());
  }

  private void validate(List<TicketId> path, List<TicketId> targets, Optional<UUID> batch) {
    if (new HashSet<>(targets).size() != targets.size()) {
      throw new IllegalArgumentException("Remove duplicate prerequisites.");
    }
    final Set<TicketId> visited = new HashSet<>();
    for (final TicketId target : targets) {
      check(target, path, visited, batch);
    }
  }

  private void check(TicketId target, List<TicketId> path, Set<TicketId> visited,
      Optional<UUID> batch) {
    if (path.contains(target)) {
      if (path.size() == 1) {
        throw new IllegalArgumentException("A ticket cannot depend on itself (" + target + ").");
      }
      throw new IllegalArgumentException("Dependency cycle. Remove a link in "
          + String.join(" → ", path.stream().map(TicketId::value).toList()) + " → " + target);
    }
    if (!visited.add(target)) {
      return;
    }
    final Optional<List<TicketId>> accepted = acceptedParents(target);
    if (accepted.isPresent()) {
      path.add(target);
      for (final TicketId next : accepted.orElseThrow()) {
        check(next, path, visited, batch);
      }
      path.removeLast();
      return;
    }
    if (board.locations.find(target).isEmpty()) {
      throw new IllegalArgumentException("Missing prerequisite on this board " + target);
    }
    final TicketMetadata ticket = board.at(target, board::metadata);
    if (ticket.type() == TicketType.RELEASE_CANDIDATE || ticket.type() == TicketType.DREAMING
        || ticket.health().filter(state -> state.investigating() || state.noChanges())
            .isPresent()) {
      throw new IllegalArgumentException("Choose an implementation or maintenance ticket instead of " + target);
    }
    if (batches.pendingBatch(target).filter(id -> !batch.equals(Optional.of(id))).isPresent()) {
      throw new IllegalArgumentException("Finish promoting " + target + " first.");
    }
    path.add(target);
    for (final TicketId next : list(target)) {
      check(next, path, visited, batch);
    }
    path.removeLast();
  }

  void stage(TicketWrite write, TicketId owner, List<TicketId> before, List<TicketId> after)
      throws IOException {
    for (final TicketId target : before) {
      if (!after.contains(target)) {
        links.stageRemoval(write, new TicketDependencyDbo(owner, target).id());
      }
    }
    for (final TicketId target : after) {
      if (!before.contains(target)) {
        links.stage(write, new TicketDependencyDbo(owner, target), Optional.empty());
      }
    }
  }

  Optional<String> deletionBlocker(TicketId target) {
    final List<String> dependents = board.indexed(board.locations::activeIds).stream()
        .filter(id -> list(id).contains(target))
        .map(id -> board.at(id, board::metadata).title() + " (" + id + ")").toList();
    return dependents.isEmpty() ? batches.pending(target)
        : Optional.of("Remove this prerequisite from " + String.join(", ", dependents)
            + " before deleting it.");
  }
}

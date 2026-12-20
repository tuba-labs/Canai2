package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class PromotionBatches {
  private final TicketBoard board;
  private final ChildRecords<TicketOriginDbo> origins;

  public Optional<String> pending(TicketId id) {
    return pendingBatch(id)
        .map(batch -> "Resume Create tickets in the source investigation to finish this batch.");
  }

  Optional<UUID> pendingBatch(TicketId id) {
    return origins.requireAll(id).stream().flatMap(origin -> origin.batch().stream())
        .filter(batch -> !complete(batch)).findFirst();
  }

  void requireComplete(TicketId id) {
    pending(id).ifPresent(reason -> {
      throw new TicketOptimisticLockingException(reason);
    });
  }

  public boolean complete(UUID batch) {
    if (board.view != null) {
      return board.view.pointers().batches().contains(batch);
    }
    final Path file = receipt(batch);
    return board.read(file, () -> board.files().regular(file)
        && board.files().text(file).strip().equals(batch.toString()));
  }

  public void publish(UUID batch) {
    board.indexed(() -> {
      final Path file = receipt(batch);
      board.files().createDirectories(file.getParent());
      if (board.files().regular(file) && !complete(batch)) {
        throw new IOException("Conflicting promotion batch receipt.");
      }
      board.files().writeText(file, batch + "\n");
      board.pointersChanged();
      return null;
    });
  }

  private Path receipt(UUID batch) {
    return board.files().root().resolve("promotion-batches").resolve(batch + ".txt");
  }
}

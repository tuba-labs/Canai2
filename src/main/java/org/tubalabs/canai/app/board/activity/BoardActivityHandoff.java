package org.tubalabs.canai.app.board.activity;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.restart.RestartCheckpoint;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

/** Transfer deadlines at the ownership fence. Live sockets belong to the old process. */
@Component
@Slf4j
final class BoardActivityHandoff implements RestartCheckpoint {
  private final BoardActivity activity;
  private final ObjectMapper json;
  private final Path file;

  BoardActivityHandoff(BoardActivity activity, ObjectMapper json, CanaiRuntimeDirectory runtime) {
    this.activity = activity;
    this.json = json;
    file = runtime.path().resolve("board-activity.json");
  }

  @EventListener(OwnershipAcquired.class)
  void acquire() {
    try {
      activity.restore(Files.exists(file)
          ? json.readValue(file.toFile(), new TypeReference<List<BoardActivityDbo>>() {})
          : List.of());
    } catch (final IOException failure) {
      log.warn("Could not restore board activity", failure);
      activity.restore(List.of());
    }
  }

  @Override
  public void save() {
    try {
      Files.createDirectories(file.getParent());
      final Path next = file.resolveSibling("board-activity.tmp");
      json.writeValue(next.toFile(), activity.snapshot());
      Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (final IOException failure) {
      log.warn("Could not save board activity", failure);
    }
  }
}

package org.tubalabs.canai.app.startup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.path.PathTool;
import org.tubalabs.canai.integration.path.PathToolManager;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
@Slf4j
public class StartupChecks {
  private final CanaiRuntimeDirectory runtimeDirectory;
  private final BoardBaseService boards;
  private final PathToolManager pathTools;
  private final HarnessRegistry harnesses;

  @EventListener
  void initializeStorage(OwnershipAcquired event) {
    if (!storageAvailable()) {
      if (!event.standalone()) {
        throw new IllegalStateException("Cannot activate with unavailable runtime storage.");
      }
      log.warn("Canai runtime storage is unavailable at {}", runtimeDirectory.path());
    }
  }

  public Status status() {
    final boolean storageAvailable = storageAvailable();
    final List<ToolStatus> requiredTools = pathTools.getSupportedTools().stream()
        .filter(PathTool::isCritical)
        .map(tool -> new ToolStatus(tool.name(), tool.isAvailable()))
        .sorted(Comparator.comparing(ToolStatus::name))
        .toList();
    final List<String> availableHarnesses = storageAvailable
        ? harnesses.installed().stream().map(Harness::name).toList()
        : List.of();
    return new Status(runtimeDirectory.path(), storageAvailable, requiredTools, availableHarnesses);
  }

  public boolean ready() {
    return status().ready();
  }

  private boolean storageAvailable() {
    try {
      final Path root = boards.prepareBoardsDirectory();
      final Path runtime = runtimeDirectory.path();
      return Files.isReadable(runtime) && Files.isWritable(runtime)
          && Files.isReadable(root) && Files.isWritable(root);
    } catch (final IOException e) {
      log.debug("Could not prepare Canai runtime storage", e);
      return false;
    }
  }

  public record Status(Path runtimeDirectory, boolean storageAvailable,
                       List<ToolStatus> requiredTools, List<String> availableHarnesses) {
    public boolean ready() {
      return storageAvailable && requiredTools.stream().allMatch(ToolStatus::available)
          && !availableHarnesses.isEmpty();
    }
  }

  public record ToolStatus(String name, boolean available) {
  }
}

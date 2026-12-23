package org.tubalabs.canai.app.usage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.RunUsage;

@Service
@RequiredArgsConstructor
@Slf4j
public final class UsageHistory {
  private final CanaiRuntimeDirectory runtime;
  private final Map<String, BoardUsage> boards = new HashMap<>();
  private final Set<String> missing = ConcurrentHashMap.newKeySet();
  private volatile Long started;

  @EventListener(OwnershipAcquired.class)
  synchronized void start() {
    boards.clear();
    try {
      final Path marker = root().resolve("tracking.json");
      if (Files.notExists(marker)) {
        UsageFiles.save(marker, System.currentTimeMillis());
      }
      started = UsageFiles.read(marker, Long.class);
    } catch (final IOException | RuntimeException unavailable) {
      started = null;
      log.warn("Board usage tracking start unavailable.");
    }
  }

  private Path root() throws IOException {
    return UsageFiles.directory(runtime.path().resolve("board-usage"));
  }

  synchronized BoardUsage board(String id) throws IOException {
    if (!boards.containsKey(id)) {
      final Path root = root();
      final Path folder = root.resolve(id).normalize();
      if (!root.equals(folder.getParent())) {
        throw new IOException("Invalid board.");
      }
      boards.put(id, new BoardUsage(UsageFiles.directory(folder)));
    }
    return boards.get(id);
  }

  public Long started() {
    return started;
  }

  /** Discover persisted boards even before their first activity after a restart. */
  public TokenReport tokens(long from, long to) {
    final TokenReport.Builder tokens = new TokenReport.Builder(to - from);
    final Long tracking = started;
    boolean incomplete = tracking == null || !missing.isEmpty();
    try (final Stream<Path> entries = Files.list(root())) {
      for (final Path entry : entries.toList()) {
        if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
          continue;
        }
        if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
          incomplete = true;
          continue;
        }
        try {
          final BoardUsage usage = board(entry.getFileName().toString());
          incomplete |= !usage.read(from, to,
              (hour, dimensions, part, dreams) -> tokens.add(hour, part));
        } catch (final IOException | RuntimeException unavailable) {
          incomplete = true;
        }
      }
    } catch (final IOException | RuntimeException unavailable) {
      incomplete = true;
    }
    return tokens.build(tracking, incomplete);
  }

  public UsageReport report(String board, long from, long to, Map<String, String> filters) {
    try {
      final UsageReport report = board(board).report(from, to, filters);
      report.incomplete |= started == null || missing.contains(board);
      return report;
    } catch (final IOException | RuntimeException unavailable) {
      final UsageReport report = new UsageReport(filters);
      report.incomplete = true;
      return report;
    }
  }

  public List<UsageDbo> details(String board, long from, long to, Map<String, String> filters)
      throws IOException {
    return board(board).details(from, to, filters);
  }

  public void independent(String board, String name, Instant invocation, boolean success) {
    final long at = invocation.toEpochMilli();
    record(board, UsageDbo.builder().id(UUID.randomUUID()).start(at).end(at)
        .kind(UsageDbo.Kind.MCP).dimensions(Dimensions.independent("Independent MCP"))
        .usage(new RunUsage(List.of(), Map.of("canai." + name, 1L), Map.of(name, 1L), Map.of(),
            success ? 0 : 1)).build());
  }

  void record(String board, UsageDbo item) {
    try {
      board(board).record(item);
    } catch (final IOException | RuntimeException unavailable) {
      missed(board);
    }
  }

  void missed(String board) {
    missing.add(board);
    log.warn("Partial board usage coverage.");
    try {
      board(board).missed();
    } catch (final IOException | RuntimeException unavailable) {
      // The in-memory warning remains available if the runtime is read-only.
    }
  }
}

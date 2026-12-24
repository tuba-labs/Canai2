package org.tubalabs.canai.app.notification.problems;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardIssue.Area;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache.Check;
import org.tubalabs.canai.app.notification.problems.BoardProblemSource.Snapshot;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Publish the check header and its rows atomically outside both Git checkouts. */
@Repository
@RequiredArgsConstructor
final class ProblemCacheRepository {
  private static final JsonMapper JSON = JsonMapper.builder()
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .defaultPropertyInclusion(JsonInclude.Value.construct(JsonInclude.Include.NON_NULL,
          JsonInclude.Include.ALWAYS)).build();
  private final CanaiRuntimeDirectory runtime;

  Optional<Check> load(BoardBaseDbo board) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path path = file(board);
    if (!files.regular(path)) {
      return Optional.empty();
    }
    final List<String> lines = files.text(path).lines().toList();
    final HeaderDbo header = JSON.readValue(lines.getFirst(), HeaderDbo.class);
    if (!key(board).equals(header.board()) || header.id() == null
        || header.rows() != lines.size() - 1 || !header.checked() && header.rows() != 0) {
      throw new IOException("Invalid Problems cache header.");
    }
    final List<Problem> details = new ArrayList<>();
    final List<BoardIssue> issues = new ArrayList<>();
    final Set<Area> unknown = EnumSet.noneOf(Area.class);
    for (final String line : lines.subList(1, lines.size())) {
      final RowDbo row = JSON.readValue(line, RowDbo.class);
      if (!header.id().equals(row.check())) {
        throw new IOException("Mismatched Problems cache row.");
      }
      if (row.detail() != null) {
        details.add(row.detail());
      } else if (row.issue() != null) {
        issues.add(row.issue());
      } else {
        unknown.add(row.unknown());
      }
    }
    return Optional.of(new Check(Instant.ofEpochMilli(header.at()), header.checked()
        ? Optional.of(new Snapshot(issues, unknown, details)) : Optional.empty()));
  }

  void save(BoardBaseDbo board, Check check) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    final Path path = file(board);
    final UUID id = UUID.randomUUID();
    final List<RowDbo> rows = new ArrayList<>();
    check.result().ifPresent(result -> {
      result.details().forEach(item -> rows.add(new RowDbo(id, item, null, null)));
      result.issues().forEach(issue -> rows.add(new RowDbo(id, null, issue, null)));
      result.unknown().forEach(area -> rows.add(new RowDbo(id, null, null, area)));
    });
    final HeaderDbo header = new HeaderDbo(key(board), id, check.at().toEpochMilli(),
        check.result().isPresent(), rows.size());
    final StringBuilder text = new StringBuilder(JSON.writeValueAsString(header)).append('\n');
    for (final RowDbo row : rows) {
      text.append(JSON.writeValueAsString(row)).append('\n');
    }
    files.createDirectories(path.getParent());
    files.writeText(path, text.toString());
  }

  private Path file(BoardBaseDbo board) {
    return runtime.path().resolve("boards").resolve(board.id()).resolve(".problems.jsonl");
  }

  private static UUID key(BoardBaseDbo board) {
    return UUID.nameUUIDFromBytes((board.id() + "\n" + board.gitPath())
        .getBytes(StandardCharsets.UTF_8));
  }

  private record HeaderDbo(UUID board, UUID id, long at, boolean checked, int rows) {
  }

  private record RowDbo(UUID check, Problem detail, BoardIssue issue, Area unknown) {
  }
}

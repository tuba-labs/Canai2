package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

@Component
@RequiredArgsConstructor
@Slf4j
public class HookProblems {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;
  private final ApplicationEventPublisher events;

  private Path directory(BoardBaseDbo board) {
    return runtime.path().resolve("runs").resolve(board.id()).resolve("hook-problems");
  }

  public void record(BoardBaseDbo board, HookProblemDbo problem) {
    try {
      final String file = problem.ticketId() + "-" + problem.version() + "-" + problem.hook();
      yaml.save(directory(board).resolve(file + ".yml"), problem);
      events.publishEvent(new HookFailed(board.id(), board.name(), problem.ticketId(),
          problem.hook(), problem.version()));
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not save hook failure for {}", problem.ticketId(), e);
    }
  }

  public List<HookProblemDbo> list(BoardBaseDbo board) throws IOException {
    final Path directory = directory(board);
    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
      return List.of();
    }
    final List<HookProblemDbo> problems = new ArrayList<>();
    try (final Stream<Path> files = Files.list(directory)) {
      for (final Path file : files.filter(path -> path.toString().endsWith(".yml")).toList()) {
        yaml.load(file, HookProblemDbo.class).ifPresent(problems::add);
      }
    }
    problems.sort(Comparator.comparingLong(HookProblemDbo::timestamp).reversed());
    return List.copyOf(problems);
  }
}

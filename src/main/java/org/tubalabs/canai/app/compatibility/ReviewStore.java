package org.tubalabs.canai.app.compatibility;

import static org.tubalabs.canai.app.compatibility.ReviewEvidence.JSON;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.compatibility.InstructionReview.Inputs;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.git.GitDocuments;
import org.tubalabs.canai.integration.git.GitDocuments.Blob;
import org.tubalabs.canai.integration.git.GitDocuments.Tree;
import org.tubalabs.canai.integration.git.GitSkills.Target;
import org.tubalabs.canai.tools.RepositoryFiles;

@Component
@RequiredArgsConstructor
@Slf4j
public final class ReviewStore {
  private static final int VERSION = 1;
  private static final String ASSESSMENT = "assessment.json";
  private static final String INTERRUPTED = "interrupted.json";
  private final CanaiRuntimeDirectory runtime;
  private final GitDocuments git;

  Optional<Result> restore(Inputs inputs, Target target, Tree tree) {
    try {
      final Optional<ReviewDbo> saved = read(inputs.board(), ASSESSMENT, ReviewDbo.class);
      if (saved.isEmpty() || saved.get().version() != VERSION
          || !saved.get().criteria().equals(ReviewScope.criteria())) {
        return Optional.empty();
      }
      final Assessment assessment = saved.get().assessment();
      final Map<String, Blob> watched = ReviewScope.watched(tree, assessment);
      if (!saved.get().fingerprint().equals(ReviewScope.fingerprint(inputs, assessment, watched))) {
        return Optional.empty();
      }
      final ReviewEvidence evidence = ReviewEvidence.verify(assessment, git, target, tree,
          inputs.entries(), false);
      return Optional.of(new Result(UUID.randomUUID(), inputs, evidence.source(),
          evidence.assessment(), watched, true));
    } catch (final IOException | RuntimeException invalid) {
      log.warn("Cannot restore instruction assessment for {}", inputs.board().id());
      return Optional.empty();
    }
  }

  void save(Result result) {
    final BoardBaseDbo board = result.inputs().board();
    try {
      write(board, ASSESSMENT, new ReviewDbo(VERSION, ReviewScope.criteria(),
          ReviewScope.fingerprint(result.inputs(), result.assessment(), result.watched()),
          result.assessment()));
    } catch (final IOException | RuntimeException unavailable) {
      log.warn("Cannot save instruction assessment for {}", board.id());
    }
  }

  void interrupted(Inputs inputs) {
    // Interruption can otherwise close the file channel before the next owner sees the receipt.
    final boolean interrupted = Thread.interrupted();
    try {
      write(inputs.board(), INTERRUPTED, new InterruptionDbo(ReviewScope.identity(inputs),
          System.currentTimeMillis()));
    } catch (final IOException | RuntimeException unavailable) {
      log.warn("Cannot save instruction interruption for {}", inputs.board().id());
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  Optional<Instant> interruption(Inputs inputs) {
    try {
      final Optional<InterruptionDbo> saved = read(inputs.board(), INTERRUPTED,
          InterruptionDbo.class);
      if (saved.isPresent() && saved.get().inputs().equals(ReviewScope.identity(inputs))) {
        return Optional.of(Instant.ofEpochMilli(saved.get().at()))
            .filter(at -> !at.isAfter(Instant.now()));
      }
    } catch (final IOException | RuntimeException invalid) {
      log.warn("Cannot read instruction interruption for {}", inputs.board().id());
    }
    return Optional.empty();
  }

  void invalidate(BoardBaseDbo board) {
    remove(board, ASSESSMENT);
    resume(board);
  }

  void resume(BoardBaseDbo board) {
    remove(board, INTERRUPTED);
  }

  private void remove(BoardBaseDbo board, String name) {
    try {
      final Path file = file(board, name);
      if (new RepositoryFiles(runtime.path()).regular(file)) {
        Files.deleteIfExists(file);
      }
    } catch (final IOException | RuntimeException unavailable) {
      log.warn("Cannot clear instruction review data for {}", board.id());
    }
  }

  private <T> Optional<T> read(BoardBaseDbo board, String name, Class<T> type) throws IOException {
    final Path file = file(board, name);
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    return files.regular(file) ? Optional.of(JSON.readValue(files.text(file), type))
        : Optional.empty();
  }

  private void write(BoardBaseDbo board, String name, Object value) throws IOException {
    final Path file = file(board, name);
    final RepositoryFiles files = new RepositoryFiles(runtime.path());
    files.createDirectories(file.getParent());
    files.writeText(file, JSON.writeValueAsString(value));
  }

  private Path file(BoardBaseDbo board, String name) {
    return runtime.path().resolve("instruction-reviews").resolve(board.id()).resolve(name);
  }

  private record InterruptionDbo(String inputs, long at) {
  }
}

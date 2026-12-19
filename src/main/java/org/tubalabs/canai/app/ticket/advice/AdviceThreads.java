package org.tubalabs.canai.app.ticket.advice;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessThread;

/** Board history is editable. Only a successful local turn can authorize a single resume. */
@Component
@Slf4j
final class AdviceThreads {
  private final Path directory;
  private final YAMLMapper yaml;

  AdviceThreads(CanaiRuntimeDirectory runtime, @Qualifier("yamlMapper") YAMLMapper yaml) {
    directory = runtime.path().resolve("advice-resumes");
    this.yaml = yaml;
  }

  synchronized Optional<HarnessThread> take(AdviceResumeDbo expected) {
    final Path path = file(expected.thread());
    try {
      if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
          && expected.equals(yaml.readValue(Files.readAllBytes(path), AdviceResumeDbo.class))) {
        Files.delete(path);
        return Optional.of(new HarnessThread(expected.thread(), false));
      }
    } catch (final IOException unavailable) {
      log.warn("Cannot verify previous advice turn {}", expected.exchange(), unavailable);
    }
    return Optional.empty();
  }

  synchronized void remember(AdviceResumeDbo turn, Optional<HarnessThread> source) {
    if (source.filter(saved -> saved.id().equals(turn.thread()) == saved.fork()).isPresent()) {
      throw new AgentException("The engine returned an unexpected advice thread.");
    }
    final Path path = file(turn.thread());
    try {
      Files.createDirectories(directory);
      Files.write(path, yaml.writeValueAsBytes(turn), StandardOpenOption.CREATE_NEW);
    } catch (final FileAlreadyExistsException duplicate) {
      try {
        Files.deleteIfExists(path);
      } catch (final IOException failure) {
        duplicate.addSuppressed(failure);
      }
      throw new AgentException("The engine returned a duplicate advice thread.", duplicate);
    } catch (final IOException unavailable) {
      log.warn("Cannot save advice resume information for {}", turn.exchange(), unavailable);
    }
  }

  private Path file(UUID thread) {
    return directory.resolve(thread + ".yml");
  }
}

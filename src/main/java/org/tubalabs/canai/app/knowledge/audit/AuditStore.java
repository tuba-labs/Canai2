package org.tubalabs.canai.app.knowledge.audit;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Publish the header last so an interrupted review never replaces a complete report. */
@Slf4j
final class AuditStore {
  private static final JsonMapper JSON = JsonMapper.builder().addModule(new Jdk8Module())
      .addModule(new JavaTimeModule()).build();
  private final RepositoryFiles files;
  private final Path root;
  private final Path header;

  AuditStore(Path registration) throws IOException {
    files = new RepositoryFiles(registration.getParent());
    root = registration.resolve("knowledge-audit");
    header = root.resolve("latest.json");
  }

  Optional<AuditRunDbo> latest() throws IOException {
    return files.regular(header)
        ? Optional.of(JSON.readValue(files.text(header), AuditRunDbo.class)) : Optional.empty();
  }

  void publish(AuditRunDbo run) throws IOException {
    final Optional<AuditRunDbo> previous = latest();
    files.writeText(header, JSON.writeValueAsString(run));
    if (previous.isPresent() && !previous.get().id().equals(run.id())) {
      try {
        discard(previous.get().id());
      } catch (final IOException cleanup) {
        log.warn("Could not remove superseded knowledge audit {}", previous.get().id(), cleanup);
      }
    }
  }

  void discard(UUID id) throws IOException {
    final Path path = root.resolve(id.toString());
    if (files.directory(path)) {
      FileSystemUtils.deleteRecursively(path);
    }
  }

  AuditReviewDbo read(UUID report, UUID entry) throws IOException {
    final AuditReviewDbo item = JSON.readValue(files.text(path(report, entry)),
        AuditReviewDbo.class);
    if (!item.report().equals(report) || !item.finding().entry().equals(entry)) {
      throw new IOException("Inconsistent audit entry.");
    }
    return item;
  }

  void save(AuditReviewDbo item) throws IOException {
    files.writeText(path(item.report(), item.finding().entry()), JSON.writeValueAsString(item));
  }

  private Path path(UUID report, UUID entry) {
    return root.resolve(report.toString()).resolve(entry + ".json");
  }
}

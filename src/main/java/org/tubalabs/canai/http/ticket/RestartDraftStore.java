package org.tubalabs.canai.http.ticket;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.http.ticket.RestartDraftDbo.Release;
import org.tubalabs.canai.http.ticket.TicketDraftSession.Key;

@Component
@RequiredArgsConstructor
final class RestartDraftStore {
  private final ObjectMapper json;

  void save(Path directory, TicketDraftSession drafts) throws IOException {
    for (final Entry<Key, TicketRewriteDraft> entry : drafts.rewrites().entrySet()) {
      final TicketRewriteDraft draft = entry.getValue();
      final Path path = write(directory, new RestartDraftDbo(entry.getKey(), draft.candidate(),
          draft.registered(), Optional.empty()));
      new RestartAttempts(json, path.resolve("attempts")).save(entry.getKey(), draft.history());
    }
    for (final Entry<Key, ReleaseCandidateDraft> entry : drafts.releases().entrySet()) {
      final ReleaseCandidateDraft draft = entry.getValue();
      final Release release = new Release(draft.openedAt(), draft.sourceBranch());
      write(directory, new RestartDraftDbo(entry.getKey(), draft.candidateId(), draft.registered(),
          Optional.of(release)));
    }
  }

  private Path write(Path directory, RestartDraftDbo record) throws IOException {
    final Path path = Files.createDirectories(directory.resolve(UUID.randomUUID().toString()));
    json.writeValue(path.resolve("draft.json").toFile(), record);
    return path;
  }

  TicketDraftSession read(Path directory) throws IOException {
    final TicketDraftSession drafts = new TicketDraftSession();
    try (final Stream<Path> paths = Files.list(directory)) {
      for (final Path path : paths.toList()) {
        final RestartDraftDbo draft = json.readValue(path.resolve("draft.json").toFile(),
            RestartDraftDbo.class);
        final Key key = draft.key();
        if (draft.release().isPresent()) {
          final Release release = draft.release().orElseThrow();
          final ReleaseCandidateDraft candidate = new ReleaseCandidateDraft(key.id(),
              draft.candidate(), release.openedAt(), release.sourceBranch());
          draft.registered().ifPresent(id -> candidate.register(() -> id));
          drafts.release(key.board(), candidate);
        } else {
          final RestartAttempts attempts = new RestartAttempts(json, path.resolve("attempts"));
          drafts.restore(key, TicketRewriteDraft.restore(draft.candidate(), draft.registered(),
              attempts.read(key)));
        }
      }
    }
    return drafts;
  }
}

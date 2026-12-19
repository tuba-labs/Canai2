package org.tubalabs.canai.http.ticket;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.http.ticket.TicketDraftSession.Key;

@RequiredArgsConstructor
final class RestartAttempts {
  private final ObjectMapper json;
  private final Path directory;

  void save(Key key, List<TicketPromptAttempt> history) throws IOException {
    int position = 0;
    for (final TicketPromptAttempt attempt : history) {
      final RestartAttemptDbo item = new RestartAttemptDbo(key, position++, attempt);
      json.writeValue(Files.createDirectories(directory)
          .resolve(attempt.request().id() + ".json").toFile(), item);
    }
  }

  List<TicketPromptAttempt> read(Key key) throws IOException {
    if (!Files.exists(directory)) {
      return List.of();
    }
    final List<RestartAttemptDbo> items = new ArrayList<>();
    try (final Stream<Path> paths = Files.list(directory)) {
      for (final Path path : paths.toList()) {
        final RestartAttemptDbo item = json.readValue(path.toFile(), RestartAttemptDbo.class);
        if (!key.equals(item.draft())) {
          throw new IOException("Mismatched rewrite history.");
        }
        items.add(item);
      }
    }
    return items.stream().sorted(Comparator.comparingInt(RestartAttemptDbo::position))
        .map(RestartAttemptDbo::attempt).toList();
  }
}

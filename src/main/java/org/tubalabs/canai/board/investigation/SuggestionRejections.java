package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.Conversation.Turn;

/** Proposal numbers are stable within one completed exchange. */
@RequiredArgsConstructor
final class SuggestionRejections {
  private final InvestigationFiles files;

  void reject(Turn turn, int number) throws IOException {
    turn.proposal(number);
    if (turn.promotions().stream().anyMatch(receipt -> receipt.number() == number)) {
      throw new InvestigationConflict("This ticket is already registered.");
    }
    files.save(directory(turn.message(), turn.attempt()).resolve(number + ".yml"),
        new RejectionDbo(turn.attempt().id(), number));
  }

  void undo(Turn turn, int number) throws IOException {
    if (!turn.rejected().contains(number)) {
      throw new InvestigationConflict("This ticket suggestion is not rejected.");
    }
    final Path file = directory(turn.message(), turn.attempt()).resolve(number + ".yml");
    files.requireFile(file);
    Files.delete(file);
  }

  List<Integer> list(TurnDbo message, ExchangeDbo exchange) throws IOException {
    final List<Integer> rejected = new ArrayList<>();
    for (final Path path : files.entries(directory(message, exchange))) {
      if (path.getFileName().toString().startsWith(".")) {
        continue;
      }
      final RejectionDbo item = files.read(path, RejectionDbo.class);
      if (!exchange.id().equals(item.exchange()) || item.number() < 1
          || !path.getFileName().toString().equals(item.number() + ".yml")) {
        throw new IOException("Invalid ticket rejection identity.");
      }
      rejected.add(item.number());
    }
    return rejected.stream().sorted().toList();
  }

  private Path directory(TurnDbo turn, ExchangeDbo exchange) {
    return files.attempt(turn, exchange).resolve("rejections");
  }

  private record RejectionDbo(UUID exchange, int number) {
  }
}

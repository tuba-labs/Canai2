package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/** Stage the selection with the question so retries always use that question's perspective. */
@RequiredArgsConstructor
final class InvestigationCategories {
  private final InvestigationFiles files;

  void stage(Path message, UUID turn, List<String> categories) throws IOException {
    for (final String name : categories) {
      final UUID id = UUID.randomUUID();
      files.save(message.resolve("categories").resolve(id.toString()).resolve("metadata.yml"),
          new InvestigationCategoryDbo(turn, id, name));
    }
  }

  List<String> list(TurnDbo turn) throws IOException {
    return list(files.turn(turn), turn.id());
  }

  List<String> list(Path message, UUID turn) throws IOException {
    final List<String> result = new ArrayList<>();
    for (final Path dir : files.children(message.resolve("categories"))) {
      final InvestigationCategoryDbo item = files.read(dir.resolve("metadata.yml"),
          InvestigationCategoryDbo.class);
      if (!turn.equals(item.turnId()) || !dir.getFileName().toString().equals(
          item.id().toString())) {
        throw new IOException("Invalid message category identity.");
      }
      result.add(item.category());
    }
    return result.stream().sorted().toList();
  }
}

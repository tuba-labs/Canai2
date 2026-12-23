package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.memories.CategoryAliases;

/** Stage the selection with the question so retries always use that question's perspective. */
@RequiredArgsConstructor
final class InvestigationCategories {
  private final InvestigationFiles files;
  private Supplier<CategoryAliases> catalog = () -> CategoryAliases.NONE;

  void resolveWith(Supplier<CategoryAliases> resolver) {
    catalog = resolver;
  }

  void stage(Path message, UUID turn, List<String> categories) throws IOException {
    final CategoryAliases index = catalog.get();
    for (final String name : index.selection(categories)) {
      final UUID id = UUID.randomUUID();
      files.save(message.resolve("categories").resolve(id.toString()).resolve("metadata.yml"),
          new InvestigationCategoryDbo(turn, id, name, index.primary(name).orElse(null)));
    }
  }

  List<String> list(TurnDbo turn) throws IOException {
    return list(files.turn(turn), turn.id());
  }

  List<String> selection(TurnDbo turn) throws IOException {
    return read(files.turn(turn), turn.id(), true);
  }

  List<String> list(Path message, UUID turn) throws IOException {
    return read(message, turn, false);
  }

  private List<String> read(Path message, UUID turn, boolean reuse) throws IOException {
    final CategoryAliases index = catalog.get();
    final List<String> result = new ArrayList<>();
    for (final Path dir : files.children(message.resolve("categories"))) {
      final InvestigationCategoryDbo item = files.read(dir.resolve("metadata.yml"),
          InvestigationCategoryDbo.class);
      if (!turn.equals(item.turnId()) || !dir.getFileName().toString().equals(
          item.id().toString())) {
        throw new IOException("Invalid message category identity.");
      }
      if (reuse) {
        final String reference = item.categoryId() == null ? index.original(item.category())
            : item.categoryId().toString();
        result.add(index.byId().isEmpty() ? item.category() : index.canonical(reference));
      } else {
        result.add(item.category());
      }
    }
    return result.stream().distinct().sorted().toList();
  }
}

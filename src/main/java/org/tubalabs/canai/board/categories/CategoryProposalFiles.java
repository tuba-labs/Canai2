package org.tubalabs.canai.board.categories;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** One independently replaceable review per unordered pair and material evidence digest. */
public final class CategoryProposalFiles {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final RepositoryFiles files;
  private final Path directory;

  public CategoryProposalFiles(Path checkout) throws IOException {
    files = new RepositoryFiles(checkout);
    directory = checkout.toAbsolutePath().normalize().resolve(CanaiDirectory.NAME)
        .resolve("knowledge/.category-reviews");
  }

  public List<CategoryProposalDbo> list() throws IOException {
    final List<CategoryProposalDbo> records = new ArrayList<>();
    for (final Path file : files.entries(directory)) {
      if (file.getFileName().toString().endsWith(".json")) {
        final CategoryProposalDbo item = JSON.readValue(files.text(file),
            CategoryProposalDbo.class);
        if (!path(item).equals(file)) {
          throw new IOException("Inconsistent category review.");
        }
        records.add(item);
      }
    }
    return List.copyOf(records);
  }

  public void save(CategoryProposalDbo item) throws IOException {
    files.writeText(path(item), JSON.writeValueAsString(item));
  }

  private Path path(CategoryProposalDbo item) {
    if (!item.evidence().matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Invalid category evidence.");
    }
    return directory.resolve(item.evidence() + ".json");
  }
}

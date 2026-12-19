package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

/** Publish a single revision pointer after the Lesson body and its category records. */
final class LessonFiles {
  private static final YAMLMapper YAML = RepositoryYaml.builder().build();
  private final RepositoryFiles files;
  private final Path root;

  LessonFiles(Path checkout) throws IOException {
    files = new RepositoryFiles(checkout);
    root = checkout.toAbsolutePath().normalize().resolve(CanaiDirectory.NAME).resolve("lessons");
  }

  void save(LessonDbo lesson, Optional<UUID> base, boolean deleted) throws IOException {
    final Path folder = root.resolve(lesson.entryId().toString());
    final Path version = folder.resolve(lesson.revision().toString());
    if (!deleted) {
      files.writeText(version.resolve("body.md"), lesson.content());
      for (int i = 0; i < lesson.categories().size(); i++) {
        final Category category = new Category(lesson.entryId(), lesson.categories().get(i));
        files.writeText(version.resolve("categories").resolve(i + ".yml"),
            YAML.writeValueAsString(category));
      }
    }
    final Header header = new Header(lesson.entryId(), lesson.revision(), base, deleted,
        lesson.summary(), lesson.categories().size(), Optional.ofNullable(lesson.origin()));
    files.writeText(folder.resolve("metadata.yml"), YAML.writeValueAsString(header));
  }

  List<LessonDbo> apply(List<LessonDbo> published) throws IOException {
    final Map<UUID, LessonDbo> current = new LinkedHashMap<>();
    published.forEach(lesson -> current.put(lesson.entryId(), lesson));
    for (final Path folder : files.entries(root)) {
      final Path metadata = folder.resolve("metadata.yml");
      if (!files.regular(metadata)) {
        continue;
      }
      final Header header = YAML.readValue(files.text(metadata), Header.class);
      if (!folder.equals(root.resolve(header.id().toString())) || header.count() < 0) {
        throw new IOException("Invalid Lesson metadata at " + metadata);
      }
      final Optional<UUID> latest = Optional.ofNullable(current.get(header.id()))
          .map(LessonDbo::revision);
      if (header.base().equals(latest)) {
        if (header.deleted()) {
          current.remove(header.id());
        } else {
          current.put(header.id(), read(folder, header));
        }
      }
    }
    return List.copyOf(current.values());
  }

  private LessonDbo read(Path folder, Header header) throws IOException {
    final Path version = folder.resolve(header.revision().toString());
    final List<String> categories = new ArrayList<>();
    for (int i = 0; i < header.count(); i++) {
      final Path path = version.resolve("categories").resolve(i + ".yml");
      final Category item = YAML.readValue(files.text(path), Category.class);
      if (!header.id().equals(item.lessonId())) {
        throw new IOException("Mismatched Lesson category at " + path);
      }
      categories.add(MemoryCategoryName.require(item.name()));
    }
    return new LessonDbo(header.id(), header.summary(), files.text(version.resolve("body.md")),
        categories, header.origin().orElse(null), header.revision());
  }

  private record Header(UUID id, UUID revision, Optional<UUID> base, boolean deleted,
                        String summary, int count, Optional<KnowledgeOrigin> origin) {
  }

  private record Category(UUID lessonId, String name) {
  }
}

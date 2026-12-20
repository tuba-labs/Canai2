package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

/** One visibility marker publishes all the review records and Lesson revisions together. */
final class KnowledgeFiles {
  private static final YAMLMapper YAML = RepositoryYaml.builder().build();
  private final RepositoryFiles files;
  private final LessonFiles edits;
  private final Path root;

  KnowledgeFiles(Path boardDirectory) throws IOException {
    files = new RepositoryFiles(boardDirectory);
    edits = new LessonFiles(boardDirectory);
    root = boardDirectory.toAbsolutePath().normalize().resolve(CanaiDirectory.NAME)
        .resolve("knowledge");
  }

  Path reviews(UUID exchange) {
    return directory(exchange).resolve("reviews");
  }

  void save(LessonDbo lesson) throws IOException {
    MemoryCategoryName.single(lesson.categories());
    final Path folder = directory(lesson.origin().exchange()).resolve("lessons");
    files.writeText(folder.resolve(lesson.entryId() + ".yml"), YAML.writeValueAsString(lesson));
  }

  List<LessonDbo> lessons() throws IOException {
    return edits.apply(publishedLessons());
  }

  List<LessonDbo> publishedLessons() throws IOException {
    final List<LessonDbo> result = new ArrayList<>();
    for (final KnowledgePublicationDbo published : publications(true)) {
      final Path folder = directory(published.origin().exchange()).resolve("lessons");
      for (final Path file : files.entries(folder)) {
        if (file.getFileName().toString().endsWith(".yml")) {
          final LessonDbo lesson = YAML.readValue(files.text(file), LessonDbo.class);
          if (!file.equals(folder.resolve(lesson.entryId() + ".yml"))
              || !lesson.origin().equals(published.origin())) {
            throw new IOException("Inconsistent Lesson identity at " + file);
          }
          result.add(lesson);
        }
      }
    }
    return List.copyOf(result);
  }

  List<KnowledgePublicationDbo> publications(boolean published) throws IOException {
    final List<KnowledgePublicationDbo> result = new ArrayList<>();
    for (final Path folder : files.entries(root)) {
      if (folder.getFileName().toString().startsWith(".")) {
        continue;
      }
      final Path metadata = folder.resolve("publication.yml");
      final Path marker = folder.resolve("published");
      if (files.regular(metadata) && files.regular(marker) == published) {
        final KnowledgePublicationDbo item = YAML.readValue(files.text(metadata),
            KnowledgePublicationDbo.class);
        if (!folder.equals(directory(item.origin().exchange()))
            || (published && !item.verified().equals(files.text(marker)))) {
          throw new IOException("Inconsistent knowledge publication at " + folder);
        }
        result.add(item);
      }
    }
    return result.stream().sorted(Comparator.comparingLong(KnowledgePublicationDbo::order))
        .toList();
  }

  void prepare(KnowledgePublicationDbo publication) throws IOException {
    files.writeText(directory(publication.origin().exchange()).resolve("publication.yml"),
        YAML.writeValueAsString(publication));
  }

  void publish(KnowledgePublicationDbo publication) throws IOException {
    files.writeText(directory(publication.origin().exchange()).resolve("published"),
        publication.verified());
  }

  private Path directory(UUID exchange) {
    return root.resolve(exchange.toString());
  }
}

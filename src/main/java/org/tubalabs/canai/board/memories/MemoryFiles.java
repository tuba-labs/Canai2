package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.PortableFilename;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

final class MemoryFiles {
  private static final String CATEGORIES = ".categories.yml";
  private static final YAMLMapper CATEGORY_YAML = RepositoryYaml.builder()
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .withCoercionConfig(LogicalType.Textual, config -> config
          .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
          .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
          .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
      .build();

  private final Path root;
  private final Path directory;

  MemoryFiles(Path checkout) {
    this(checkout, CanaiDirectory.NAME + "/memories");
  }

  MemoryFiles(Path root, String relativeDirectory) {
    this.root = root.toAbsolutePath().normalize();
    directory = this.root.resolve(relativeDirectory);
  }

  Path path(String filename) {
    if (!PortableFilename.valid(filename)) {
      throw new IllegalArgumentException("Invalid memory filename: " + filename);
    }
    return directory.resolve(filename);
  }

  Optional<String> relativePath(String filename) throws IOException {
    try {
      return Optional.of(new RepositoryFiles(root).checkoutRelative(path(filename)));
    } catch (final NoSuchFileException missing) {
      return Optional.empty();
    }
  }

  Map<Path, MemoryDbo> load() throws IOException {
    final Map<Path, MemoryDbo> memories = new LinkedHashMap<>();
    if (!directoryExists()) {
      return memories;
    }
    try (final Stream<Path> entries = Files.list(directory)) {
      for (final Path file : entries.sorted().toList()) {
        final String filename = file.getFileName().toString();
        if (!filename.startsWith(".") && Files.isRegularFile(file, NOFOLLOW_LINKS)) {
          memories.put(file, read(file, filename));
        }
      }
    } catch (final UncheckedIOException e) {
      throw e.getCause();
    }
    return memories;
  }

  private MemoryDbo read(Path file, String filename) throws IOException {
    try (final InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
      path(filename);
      final ByteBuffer bytes = ByteBuffer.wrap(input.readAllBytes());
      return MemoryFile.read(filename, UTF_8.newDecoder().decode(bytes).toString());
    } catch (final IllegalArgumentException | IOException e) {
      throw new IOException("Could not read memory from " + file, e);
    }
  }

  Optional<MemoryDbo> find(Path file) throws IOException {
    if (!directoryExists()) {
      return Optional.empty();
    }
    try {
      if (!Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS).isRegularFile()) {
        throw new IOException("Expected a regular memory file at " + file);
      }
      return Optional.of(read(file, file.toRealPath().getFileName().toString()));
    } catch (final NoSuchFileException e) {
      return Optional.empty();
    }
  }

  FileTime modified(Path file) throws IOException {
    return Files.getLastModifiedTime(file, NOFOLLOW_LINKS);
  }

  void save(Path file, MemoryDbo memory) throws IOException {
    write(file, MemoryFile.write(memory));
  }

  List<String> loadCategories() throws IOException {
    if (!directoryExists()) {
      return List.of();
    }
    final Path file = directory.resolve(CATEGORIES);
    try (final InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
      final MemoryCategoriesDbo catalog = CATEGORY_YAML.readValue(input, MemoryCategoriesDbo.class);
      if (catalog == null) {
        throw new IOException("Expected a category catalog.");
      }
      return catalog.categories();
    } catch (final NoSuchFileException e) {
      return List.of();
    } catch (final IOException e) {
      throw new IOException("Could not read categories from " + file, e);
    }
  }

  void saveCategories(List<String> categories) throws IOException {
    write(directory.resolve(CATEGORIES),
        CATEGORY_YAML.writeValueAsString(new MemoryCategoriesDbo(categories)));
  }

  private void write(Path file, String content) throws IOException {
    if (!directoryExists()) {
      Files.createDirectories(directory);
    }
    requireRegularFileIfPresent(file);
    final Path temporary = Files.createTempFile(directory, ".memory-", ".tmp");
    try {
      Files.writeString(temporary, content);
      try {
        Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING);
      } catch (final AtomicMoveNotSupportedException e) {
        Files.move(temporary, file, REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  void delete(Path file) throws IOException {
    if (directoryExists()) {
      requireRegularFileIfPresent(file);
      Files.deleteIfExists(file);
    }
  }

  private boolean directoryExists() throws IOException {
    final Path parent = root.getParent();
    if ((parent != null && Files.isSymbolicLink(parent)) || !isDirectory(root)) {
      throw new IOException("Memory storage requires a directory at " + root);
    }
    return isDirectory(directory.getParent()) && isDirectory(directory);
  }

  private static boolean isDirectory(Path path) throws IOException {
    try {
      if (!Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).isDirectory()
          || !path.equals(path.toRealPath())) {
        throw new IOException("Expected a directory at " + path);
      }
      return true;
    } catch (final NoSuchFileException e) {
      return false;
    }
  }

  private static void requireRegularFileIfPresent(Path file) throws IOException {
    if (Files.exists(file, NOFOLLOW_LINKS) && !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
      throw new IOException("Expected a regular memory file at " + file);
    }
  }
}

package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.tools.RepositoryFiles;

/** The file for each UUID is the sole authority for its ownership. */
record CategoryRegistry(RepositoryFiles files, Path directory) {
  private static final ObjectMapper JSON = new ObjectMapper();

  CategoryAliases load(CategoryAliases aliases) throws IOException {
    final Map<String, CategoryDbo> records = new HashMap<>();
    final Map<String, UUID> ids = new HashMap<>();
    for (final Path path : files.entries(directory)) {
      if (path.getFileName().toString().endsWith(".category")) {
        final CategoryDbo item = JSON.readValue(files.text(path), CategoryDbo.class);
        if (!file(item.id()).equals(path) || records.put(item.id().toString(), item) != null) {
          throw new IOException("Inconsistent category ID.");
        }
        if (item.name() != null && ids.put(MemoryCategoryName.key(item.name()), item.id())
            != null) {
          throw new IOException("Duplicate category name.");
        }
      }
    }
    final Map<String, CategoryDbo> owners = new HashMap<>();
    for (final CategoryDbo item : records.values()) {
      final CategoryDbo owner = records.get(item.primary().toString());
      if (owner == null || owner.name() == null) {
        throw new IOException("Missing or indirect category owner.");
      }
      owners.put(item.id().toString(), owner);
    }
    final Map<String, String> targets = new HashMap<>();
    for (final Map.Entry<String, String> alias : aliases.targets().entrySet()) {
      final String target = alias.getValue();
      final CategoryDbo owner = owners.get(target);
      final String name = owner == null ? target : owner.name();
      final String key = alias.getKey();
      if (!key.equals(MemoryCategoryName.key(target))) {
        final UUID primary = ids.get(MemoryCategoryName.key(name));
        if (primary != null && ids.putIfAbsent(key, primary) != null) {
          throw new IOException("A category name conflicts with a legacy alias.");
        }
        targets.put(key, name);
      }
    }
    return new CategoryAliases(targets, ids, owners, legacy());
  }

  private Map<String, UUID> legacy() throws IOException {
    final Path path = directory.resolve("legacy.json");
    return files.regular(path) ? JSON.readValue(files.text(path), new TypeReference<>() {})
        : Map.of();
  }

  void remember(CategoryAliases index) throws IOException {
    final Path path = directory.resolve("legacy.json");
    if (!files.regular(path) && !index.ids().isEmpty()) {
      files.writeText(path, JSON.writeValueAsString(index.ids()));
    }
  }

  void migrateTickets(TicketGitRepoStorage tickets) throws IOException {
    final Path marker = directory.resolve("tickets-migrated");
    if (!files.regular(marker)) {
      tickets.migrateCategoryLinks();
      files.writeText(marker, "1");
    }
  }

  CategoryDbo create(String name) throws IOException {
    final UUID id = UUID.randomUUID();
    final CategoryDbo category = new CategoryDbo(id, id, name);
    if (files.occupied(file(id))) {
      throw new IOException("Category ID already assigned.");
    }
    save(category);
    return category;
  }

  void save(CategoryDbo category) throws IOException {
    files.writeText(file(category.id()), JSON.writeValueAsString(category));
  }

  void retire(CategoryAliases index, UUID source, UUID destination) throws IOException {
    // Write the primary last. Every intermediate state has direct, unique owners.
    for (final Map.Entry<String, CategoryDbo> entry : index.byId().entrySet()) {
      final UUID id = UUID.fromString(entry.getKey());
      if (entry.getValue().id().equals(source) && !id.equals(source)) {
        retire(id, destination);
      }
    }
    retire(source, destination);
  }

  private void retire(UUID id, UUID destination) throws IOException {
    if (destination == null) {
      Files.deleteIfExists(file(id));
    } else {
      save(new CategoryDbo(id, destination, null));
    }
  }

  private Path file(UUID id) {
    return directory.resolve(id + ".category");
  }
}

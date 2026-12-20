package org.tubalabs.canai.board.ticket.persistence.records;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.PortableFilename;

/**
 * Board-independent storage mapping. The folder is relative to the owning record.
 */
public record TicketDocument<T>(Class<T> type, String folder, String metadata,
                                Map<String, String> content, Set<String> optionalText) {
  public TicketDocument {
    Objects.requireNonNull(type);
    content = Map.copyOf(content);
    optionalText = Set.copyOf(optionalText);
    final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    names.add(metadata);
    if (!PortableFilename.valid(folder) || !PortableFilename.valid(metadata)
        || !content.keySet().containsAll(optionalText)) {
      throw new IllegalArgumentException("Invalid ticket document mapping for " + type.getName());
    }
    for (final String file : content.values()) {
      if (!PortableFilename.valid(file) || !names.add(file)) {
        throw new IllegalArgumentException("Invalid or duplicate document filename: " + file);
      }
    }
  }

  public TicketDocument(Class<T> type, String folder, String metadata,
      Map<String, String> content) {
    this(type, folder, metadata, content, Set.of());
  }

  public TicketDocument(Class<T> type, String folder) {
    this(type, folder, "metadata.yml", Map.of());
  }

  public Set<String> filenames(String... additional) {
    final Set<String> names = new HashSet<>(content.values());
    names.add(metadata);
    names.addAll(Set.of(additional));
    return Set.copyOf(names);
  }

  public void stage(TicketWrite.Staged write, T value, Optional<T> before) throws IOException {
    if (content.isEmpty()) {
      if (before.isEmpty() || !value.equals(before.get())) {
        write.yaml(metadata, value);
      }
      return;
    }
    final ObjectNode fields = TicketYaml.fields(value);
    final ObjectNode previous = before.map(TicketYaml::fields)
        .orElseGet(() -> TicketYaml.fields(Map.of()));
    for (final Map.Entry<String, String> part : content.entrySet()) {
      final String property = part.getKey();
      final JsonNode text = fields.remove(property);
      final JsonNode old = previous.remove(property);
      if (text == null) {
        if (!optionalText.contains(property)) {
          throw new IOException("Missing required text field " + property);
        }
        if (old != null) {
          write.remove(part.getValue());
        }
      } else if (!text.isTextual()) {
        throw new IOException("Expected a text field named " + property);
      } else if (!text.equals(old)) {
        write.text(part.getValue(), text.textValue());
      }
    }
    if (before.isEmpty() || !fields.equals(previous)) {
      write.yaml(metadata, fields);
    }
  }

  public T read(TicketFiles files, Path directory) throws IOException {
    return files.record(directory.resolve(metadata), type, () -> load(files, directory));
  }

  private T load(TicketFiles files, Path directory) throws IOException {
    if (content.isEmpty()) {
      return TicketYaml.read(files, directory.resolve(metadata), type);
    }
    final ObjectNode fields = fields(files, directory);
    for (final Map.Entry<String, String> part : content.entrySet()) {
      final Path file = directory.resolve(part.getValue());
      if (!optionalText.contains(part.getKey()) || files.regular(file)) {
        fields.put(part.getKey(), files.text(file));
      }
    }
    return TicketYaml.bind(fields, type);
  }

  public <M> M metadata(TicketFiles files, Path directory, Class<M> metadataType)
      throws IOException {
    return files.record(directory.resolve(metadata), metadataType,
        () -> loadMetadata(files, directory, metadataType));
  }

  private <M> M loadMetadata(TicketFiles files, Path directory, Class<M> metadataType)
      throws IOException {
    final ObjectNode fields = fields(files, directory);
    for (final Map.Entry<String, String> part : content.entrySet()) {
      final Path file = directory.resolve(part.getValue());
      if (optionalText.contains(part.getKey())) {
        files.regular(file);
      } else {
        files.requireFile(file);
      }
    }
    return TicketYaml.bind(fields, metadataType);
  }

  private ObjectNode fields(TicketFiles files, Path directory) throws IOException {
    final ObjectNode fields = TicketYaml.read(files, directory.resolve(metadata), ObjectNode.class);
    for (final String key : content.keySet()) {
      if (fields.has(key)) {
        throw new IOException("Unexpected inline content field " + key);
      }
    }
    return fields;
  }
}

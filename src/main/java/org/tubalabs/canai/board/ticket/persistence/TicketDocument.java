package org.tubalabs.canai.board.ticket.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

/**
 * A YAML record with named text fields stored verbatim in adjacent UTF-8 files.
 */
record TicketDocument<T>(Class<T> type, String metadata, Map<String, String> content) {
  void stage(TicketWrite write, T value) throws IOException {
    stage(write, value, Optional.empty());
  }

  void stage(TicketWrite write, T value, Optional<T> before) throws IOException {
    final ObjectNode fields = TicketYaml.fields(value);
    final ObjectNode previous = before.map(TicketYaml::fields)
        .orElseGet(() -> TicketYaml.fields(Map.of()));
    for (final Map.Entry<String, String> part : content.entrySet()) {
      final JsonNode text = fields.remove(part.getKey());
      if (!text.equals(previous.remove(part.getKey()))) {
        write.text(part.getValue(), text.textValue());
      }
    }
    if (!fields.equals(previous)) {
      write.yaml(metadata, fields);
    }
  }

  T read(TicketFiles files, Path directory) throws IOException {
    final ObjectNode fields = fields(files, directory);
    for (final Map.Entry<String, String> part : content.entrySet()) {
      fields.put(part.getKey(), files.text(directory.resolve(part.getValue())));
    }
    return TicketYaml.bind(fields, type);
  }

  <M> M metadata(TicketFiles files, Path directory, Class<M> metadataType) throws IOException {
    final ObjectNode fields = fields(files, directory);
    for (final String file : content.values()) {
      files.requireFile(directory.resolve(file));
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

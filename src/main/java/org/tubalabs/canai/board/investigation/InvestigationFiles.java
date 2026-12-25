package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

final class InvestigationFiles extends RepositoryFiles {
  private static final YAMLMapper YAML = RepositoryYaml.builder()
      .addHandler(new StoredTicketTypes()).addModule(new JavaTimeModule())
      .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
  final Path root;

  InvestigationFiles(Path checkout) throws IOException {
    this(checkout, "investigations");
  }

  InvestigationFiles(Path checkout, String folder) throws IOException {
    super(checkout);
    root = this.checkout.resolve(CanaiDirectory.NAME).resolve(folder);
  }

  Path home(UUID id) {
    return root.resolve(id.toString());
  }

  Path turn(TurnDbo turn) {
    return home(turn.investigationId()).resolve("messages").resolve(turn.id().toString());
  }

  Path attempt(TurnDbo turn, ExchangeDbo exchange) {
    return turn(turn).resolve("attempts").resolve(exchange.id().toString());
  }

  List<Path> children(Path parent) throws IOException {
    final List<Path> result = new ArrayList<>();
    for (final Path dir : entries(parent)) {
      if (!dir.getFileName().toString().startsWith(".")) {
        TicketFields.uuid(dir.getFileName().toString());
        requireDirectory(dir);
        result.add(dir);
      }
    }
    return result;
  }

  <T> T read(Path path, Class<T> type) throws IOException {
    return YAML.readValue(text(path), type);
  }

  void save(Path file, Object value) throws IOException {
    createDirectories(file.getParent());
    writeText(file, YAML.writeValueAsString(value));
  }

  /** An unpublished directory is moved into place as a unit. Its files need no second staging. */
  void stageReceipt(Path directory, PromotionDbo receipt) throws IOException {
    createDirectories(directory);
    Files.writeString(directory.resolve("metadata.yml"), YAML.writeValueAsString(receipt),
        StandardOpenOption.CREATE_NEW);
  }

  void discard(Path path) throws IOException {
    for (final Path file : entries(path)) {
      if (Files.isDirectory(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
        discard(file);
      } else {
        requireFile(file);
        Files.delete(file);
      }
    }
    Files.deleteIfExists(path);
  }
}

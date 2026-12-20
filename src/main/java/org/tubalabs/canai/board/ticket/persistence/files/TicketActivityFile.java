package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Optional;

public final class TicketActivityFile {
  public static final String NAME = "activity.yml";
  static final String STAGED = "activity-new.yml";

  private TicketActivityFile() {
  }

  public static Optional<OffsetDateTime> read(TicketFiles files, Path directory) throws IOException {
    final Path file = directory.resolve(NAME);
    return files.regular(file)
        ? Optional.of(files.record(file, TicketActivityDbo.class,
            () -> TicketYaml.read(files, file, TicketActivityDbo.class)).lastEdited())
        : Optional.empty();
  }

  static boolean stage(TicketFiles files, Path work, Path source, OffsetDateTime now)
      throws IOException {
    final Optional<OffsetDateTime> previous = read(files, source);
    if (previous.isPresent()) {
      if (!now.isAfter(previous.get())) {
        return false;
      }
      Files.copy(source.resolve(NAME), work.resolve("activity-old.yml"));
    }
    Files.write(work.resolve(STAGED), TicketYaml.bytes(new TicketActivityDbo(now)), CREATE_NEW);
    return true;
  }
}

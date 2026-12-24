package org.tubalabs.canai.board.ticket.persistence.files;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Optional;

public final class TicketActivityFile {
  public static final String NAME = "activity.yml";

  private TicketActivityFile() {
  }

  public static Optional<OffsetDateTime> read(TicketFiles files, Path directory) throws IOException {
    final Path file = directory.resolve(NAME);
    return files.regular(file)
        ? Optional.of(files.record(file, TicketActivityDbo.class,
            () -> TicketYaml.read(files, file, TicketActivityDbo.class)).lastEdited())
        : Optional.empty();
  }
}

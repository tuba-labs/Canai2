package org.tubalabs.canai.board.ticket.persistence;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;

/** Read-only adapter for the existing child repositories, pinned to one publication. */
final class PublishedFiles extends TicketFiles {
  private final PublishedTickets view;
  private final Path active;
  private final Path archive;

  PublishedFiles(TicketFiles source, PublishedTickets view) {
    super(source);
    this.view = view;
    active = activeTickets();
    archive = archivedTickets();
  }

  private CachedTicket ticket(Path path) throws IOException {
    final int index;
    if (path.startsWith(active)) {
      index = active.getNameCount();
    } else if (path.startsWith(privateTickets())) {
      index = privateTickets().getNameCount();
    } else if (path.startsWith(archive)) {
      index = archive.getNameCount() + 1;
    } else if (path.startsWith(maintenanceArchive())) {
      index = maintenanceArchive().getNameCount() + 1;
    } else {
      throw new NoSuchFileException(path.toString());
    }
    return view.require(new TicketId(path.getName(index).toString()));
  }

  @Override
  public <T> T record(Path file, Class<T> type, IoSupplier<T> unused) throws IOException {
    final Object data = CachedPrompt.read(ticket(file).records().get(file), type);
    if (!type.isInstance(data)) {
      throw new IOException("Missing ticket record " + file);
    }
    return type.cast(data instanceof ObjectNode node ? node.deepCopy() : data);
  }

  @Override
  public String text(Path file) throws IOException {
    return record(file, String.class, () -> null);
  }

  @Override
  public boolean directory(Path path) throws IOException {
    return ticket(path).tree().directories().containsKey(path);
  }

  @Override
  public List<Path> entries(Path path) throws IOException {
    return ticket(path).tree().directories().getOrDefault(path, List.of());
  }

  @Override
  public boolean regular(Path path) throws IOException {
    return ticket(path).tree().files().containsKey(path);
  }

  @Override
  public boolean occupied(Path path) throws IOException {
    return regular(path) || directory(path);
  }

  @Override
  public BasicFileAttributes fileAttributes(Path file) throws IOException {
    final BasicFileAttributes attributes = ticket(file).tree().files().get(file);
    if (attributes == null) {
      throw new NoSuchFileException(file.toString());
    }
    return attributes;
  }

  @Override
  public InputStream input(Path path) {
    throw new UnsupportedOperationException("Read binary payloads through the live repository.");
  }

  @Override
  public void createDirectories(Path path) {
    throw new UnsupportedOperationException("Read-only ticket view.");
  }

  @Override
  public void writeText(Path file, String text) {
    throw new UnsupportedOperationException("Read-only ticket view.");
  }
}

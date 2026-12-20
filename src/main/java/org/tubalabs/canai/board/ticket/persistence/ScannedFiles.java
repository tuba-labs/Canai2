package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;

/** The walk already validated every parent. Check the leaf again before opening without links. */
final class ScannedFiles extends TicketFiles {
  private final TicketTree tree;

  ScannedFiles(TicketFiles source, TicketTree tree) {
    super(source);
    this.tree = tree;
  }

  @Override
  public boolean regular(Path file) {
    return tree.files().containsKey(file);
  }

  @Override
  public BasicFileAttributes fileAttributes(Path file) throws IOException {
    final BasicFileAttributes attributes = tree.files().get(file);
    if (attributes == null || !file.equals(file.toRealPath())) {
      throw new NoSuchFileException(file.toString());
    }
    return attributes;
  }
}

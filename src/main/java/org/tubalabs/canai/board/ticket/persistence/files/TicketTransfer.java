package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Check both the live records and the physical files that will enter a different board. */
record TicketTransfer(TicketFiles files, Path root) {
  void verify() throws IOException {
    files.requireDirectory(root);
    final TicketProjection view = files.events.load(root);
    new ImportValidation(files.snapshot(root, false), view).verify(root);
    for (final String ref : view.state().binaries().values()) {
      files.events.disk.requireFile(root.resolve(ref));
    }
    verifyTree(root);
  }

  // The projection omits old payloads. Reject links and unrelated files in the directory too.
  private void verifyTree(Path directory) throws IOException {
    for (final Path entry : files.events.disk.entries(directory)) {
      if (Files.isDirectory(entry, NOFOLLOW_LINKS)) {
        verifyTree(entry);
      } else {
        files.events.disk.requireFile(entry);
        final String key = root.relativize(entry).toString().replace('\\', '/');
        if (!key.equals(TicketEvent.NAME) && !key.equals(".gitattributes")
            && !TicketEvent.binary(key) && !key.matches("versions/[^/]+/[^/]+")) {
          throw new IOException("Unexpected file in ticket directory: " + key);
        }
      }
    }
  }
}

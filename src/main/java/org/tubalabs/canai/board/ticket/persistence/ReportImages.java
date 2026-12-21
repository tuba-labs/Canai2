package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.report.ReportImageDbo;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ReportImages {
  private static final String CONTENT = "image.png";
  private final ChildRecords<ReportImageDbo> records;

  void stage(TicketWrite write, TicketId ticket, UUID exchange, ReportScreenshot image)
      throws IOException {
    final UUID id = ReportImageDbo.key(exchange, image.filename());
    records.stage(write, new ReportImageDbo(ticket, id, exchange, image.filename()),
        Optional.empty());
    try (final InputStream input = image.content()) {
      write.child(records.document().folder(), id).upload(CONTENT, input);
    }
  }

  public byte[] png(TicketId ticket, UUID exchange, String filename) {
    final UUID id = ReportImageDbo.key(exchange, filename);
    return records.board().readAt(ticket, directory -> {
      final ReportImageDbo expected = new ReportImageDbo(ticket, id, exchange, filename);
      if (!expected.equals(records.require(directory, id))) {
        throw new IOException("Report image does not match the implementation.");
      }
      final Path path = records.directory(directory, id).resolve(CONTENT);
      try (final InputStream input = records.board().files().input(path)) {
        return ReportScreenshot.readPng(input);
      }
    });
  }
}

package org.tubalabs.canai.http.ticket;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentService;

@Controller
@RequiredArgsConstructor
class TicketAttachmentController {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final StartupChecks startup;

  @GetMapping("/r/{id}/tickets/{ticketId}/attachments/{attachmentId}")
  ResponseEntity<StreamingResponseBody> download(@PathVariable("id") String id,
      @PathVariable("ticketId") String ticketId, @PathVariable("attachmentId") String attachmentId)
      throws IOException {
    if (!startup.ready()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    final TicketId key = TicketController.parseTicketId(ticketId);
    final TicketAttachmentService attachments = tickets.forBoard(board).attachments();
    final UUID fileId;
    final TicketAttachmentDbo file;
    try {
      fileId = TicketFields.uuid(attachmentId);
      file = attachments.find(key, fileId).orElseThrow();
    } catch (final IllegalArgumentException | NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown attachment", e);
    }
    final ContentDisposition disposition = ContentDisposition.attachment()
        .filename(file.originalFilename(), StandardCharsets.UTF_8).build();
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .body(output -> attachments.copyContent(key, fileId, output));
  }
}

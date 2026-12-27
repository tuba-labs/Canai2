package org.tubalabs.canai.http.knowledge;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.web.multipart.MultipartFile;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.http.ticket.TicketRegistrationChildren;

record KnowledgeUploads(List<MultipartFile> attachments, String[] attachmentIds) {
  <T> T save(KnowledgeAttachments store, Kind kind, UUID entry, String body,
      KnowledgeAttachments.Publish<T> publish) throws IOException {
    try {
      final List<TicketAttachmentUpload> uploads = TicketRegistrationChildren.uploads(
          attachments, attachmentIds);
      final StringBuilder text = new StringBuilder(body);
      if (attachmentIds == null) {
        // A native form submission has no draft IDs or caret information.
        for (final TicketAttachmentUpload upload : uploads) {
          text.append('\n').append(KnowledgeAttachments.reference(upload.id()));
        }
      }
      return store.save(kind, entry, text.toString(), uploads, publish);
    } catch (final IllegalArgumentException e) {
      throw new KnowledgeForm.Invalid("body", e);
    }
  }
}

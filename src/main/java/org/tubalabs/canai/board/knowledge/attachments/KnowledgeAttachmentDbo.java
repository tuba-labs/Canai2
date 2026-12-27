package org.tubalabs.canai.board.knowledge.attachments;

import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.MetadataText;
import org.tubalabs.canai.tools.PortableFilename;

/** Immutable metadata. The owning entry's text determines visibility at each revision. */
public record KnowledgeAttachmentDbo(@NonNull Kind kind, @NonNull UUID entryId, @NonNull UUID id,
                                     @NonNull String name, @NonNull String mimeType, long size) {
  public KnowledgeAttachmentDbo {
    if (!name.equals(AttachmentNames.original(name)) || !PortableFilename.valid(name)
        || mimeType.isBlank() || mimeType.length() > 255 || !MetadataText.singleLine(mimeType)
        || size < 0 || size > BoardFileSize.MAX_BYTES) {
      throw new IllegalArgumentException("Invalid knowledge attachment.");
    }
  }
}

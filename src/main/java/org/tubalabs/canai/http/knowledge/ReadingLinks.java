package org.tubalabs.canai.http.knowledge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachmentDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;

/** Keep user text as text. Only stored references become download links. */
record ReadingLinks(List<Part> summary, List<Part> body) {
  static Map<UUID, ReadingLinks> resolve(List<ReadingCategory> sections, KnowledgeAttachments files)
      throws IOException {
    final Map<UUID, ReadingLinks> links = new HashMap<>();
    for (final ReadingCategory section : sections) {
      for (final MemoryDbo entry : section.entries()) {
        if (TicketAttachmentReferences.matcher(entry.memory()).find()) {
          final Map<UUID, String> names = new HashMap<>();
          for (final KnowledgeAttachmentDbo file : files.list(Kind.PRODUCT, entry.entryId(),
              entry.memory())) {
            names.put(file.id(), file.name());
          }
          links.put(entry.entryId(), new ReadingLinks(parts(entry.memorySummary(), names),
              parts(entry.memory(), names)));
        }
      }
    }
    return links;
  }

  private static List<Part> parts(String text, Map<UUID, String> names) {
    final List<Part> parts = new ArrayList<>();
    final Matcher references = TicketAttachmentReferences.matcher(text);
    int start = 0;
    while (references.find()) {
      final UUID id = UUID.fromString(references.group(1));
      parts.add(new Part(text.substring(start, references.start()), null));
      parts.add(names.containsKey(id) ? new Part(names.get(id), id)
          : new Part("[Attachment unavailable]", null));
      start = references.end();
    }
    parts.add(new Part(text.substring(start), null));
    return parts;
  }

  record Part(String text, UUID file) {
  }
}

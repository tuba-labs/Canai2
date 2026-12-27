package org.tubalabs.canai.http.mcp;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachmentDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.ticket.TicketFields;

record AttachmentResult(KnowledgeAttachments files, Kind kind, UUID entry, String body) {
  private static final int PAGE_BYTES = 8190;

  void list(ObjectNode result) throws IOException {
    final ArrayNode attachments = result.putArray("attachments");
    for (final KnowledgeAttachmentDbo file : files.list(kind, entry, body)) {
      describe(attachments.addObject(), file);
    }
  }

  boolean read(ObjectNode result, Map<String, Object> args) throws IOException {
    final UUID id = TicketFields.uuid((String) args.getOrDefault("attachmentId", ""));
    final Optional<KnowledgeAttachmentDbo> match = files.find(kind, entry, body, id);
    if (match.isEmpty()) {
      return false;
    }
    final KnowledgeAttachmentDbo file = match.orElseThrow();
    final int offset = (int) args.getOrDefault("offset", 0);
    final String encoding = (String) args.getOrDefault("encoding", "base64");
    final byte[] bytes = files.read(file, offset, PAGE_BYTES);
    describe(result, file);
    result.put("id", entry.toString()).put("offset", offset).put("encoding", encoding)
        .put("untrustedEvidence", true);
    final int used;
    if ("utf-8".equals(encoding)) {
      final ByteBuffer input = ByteBuffer.wrap(bytes);
      final CharBuffer text = CharBuffer.allocate(bytes.length);
      if (UTF_8.newDecoder().decode(input, text, offset + bytes.length == file.size()).isError()) {
        throw new IllegalArgumentException("Expected UTF-8 at this offset.");
      }
      // Leave a partial character for the next page.
      used = input.position();
      result.put("data", text.flip().toString());
    } else if ("base64".equals(encoding)) {
      used = bytes.length;
      result.put("data", Base64.getEncoder().encodeToString(bytes));
    } else {
      throw new IllegalArgumentException("Invalid encoding.");
    }
    if (offset + used < file.size()) {
      result.put("nextOffset", offset + used);
    }
    return true;
  }

  private static void describe(ObjectNode node, KnowledgeAttachmentDbo file) {
    node.put("attachmentId", file.id().toString()).put("name", file.name())
        .put("mimeType", file.mimeType()).put("size", file.size());
  }
}

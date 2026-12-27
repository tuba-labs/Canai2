package org.tubalabs.canai.http.knowledge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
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
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachmentDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.memories.MemoryDbo;

@Controller
@RequiredArgsConstructor
class KnowledgeAttachmentController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  @GetMapping("/r/{id}/knowledge/{kind:product|lesson}/{entry}/attachments/{attachment}")
  ResponseEntity<StreamingResponseBody> download(@PathVariable String id, @PathVariable String kind,
      @PathVariable UUID entry, @PathVariable UUID attachment) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final boolean product = kind.equals("product");
    final Optional<String> body = product
        ? knowledge.forBoard(board).find(entry).map(MemoryDbo::memory)
        : knowledge.lessonsForBoard(board).find(entry).map(LessonDbo::content);
    final KnowledgeAttachments files = knowledge.attachments(board);
    final KnowledgeAttachmentDbo file = files.find(product ? Kind.PRODUCT : Kind.LESSON,
        entry, body.orElse(""), attachment).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown knowledge attachment"));
    final ContentDisposition disposition = ContentDisposition.attachment()
        .filename(file.name(), StandardCharsets.UTF_8).build();
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
        .contentLength(file.size()).header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header(HttpHeaders.CACHE_CONTROL, "no-store").header("X-Content-Type-Options", "nosniff")
        .body(output -> files.copy(file, output));
  }
}

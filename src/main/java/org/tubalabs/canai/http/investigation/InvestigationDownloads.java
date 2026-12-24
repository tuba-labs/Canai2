package org.tubalabs.canai.http.investigation;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;

final class InvestigationDownloads {
  private static final Set<String> IMAGES = Set.of("image/png", "image/jpeg", "image/gif");

  private InvestigationDownloads() {
  }

  static ResponseEntity<Resource> download(InvestigationRoom room,
      InvestigationFileDbo file, boolean inline) throws IOException {
    if (inline && file.answerAttempt().isPresent() && "video/webm".equals(file.mediaType())) {
      return ResponseEntity.ok().header("X-Content-Type-Options", "nosniff")
          .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
              .filename(file.name(), StandardCharsets.UTF_8).build().toString())
          .contentType(MediaType.parseMediaType(file.mediaType()))
          .body(new AbstractResource() {
            @Override
            public String getDescription() {
              return file.id().toString();
            }

            @Override
            public long contentLength() {
              return file.size();
            }

            @Override
            public InputStream getInputStream() throws IOException {
              return room.open(file);
            }
          });
    }
    final BufferedInputStream input = new BufferedInputStream(room.open(file));
    final String type;
    try {
      type = inline ? URLConnection.guessContentTypeFromStream(input) : null;
    } catch (final IOException e) {
      input.close();
      throw e;
    }
    final boolean image = type != null && IMAGES.contains(type);
    final ContentDisposition.Builder disposition = image
        ? ContentDisposition.inline() : ContentDisposition.attachment();
    return ResponseEntity.ok().header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION,
            disposition.filename(file.name(), StandardCharsets.UTF_8).build().toString())
        .contentType(image ? MediaType.parseMediaType(type) : MediaType.APPLICATION_OCTET_STREAM)
        .contentLength(file.size()).body(new InputStreamResource(input));
  }
}

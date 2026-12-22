package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.BlogPreview;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Use only the exact local PNGs from the confirmed publication. Links remain usable on a miss. */
@Component
@RequiredArgsConstructor
final class BlogScreenshots implements BlogPreview {
  private static final int MAX_BYTES = 10 * 1024 * 1024;
  private final BoardBaseService boards;

  @Override
  public Optional<byte[]> png(BlogPost post) {
    if (post.imageCount() == 0) {
      return Optional.empty();
    }
    try {
      final Optional<BoardBaseDbo> board = boards.find(post.board());
      if (board.isEmpty()) {
        return Optional.empty();
      }
      final Path checkout = boards.boardCheckoutDirectory(board.get());
      final String prefix = post.imagePrefix();
      final TicketId ticket = new TicketId(prefix.substring(prefix.lastIndexOf('/') + 1)
          .replaceFirst("-[0-9]+-$", ""));
      final Path site = BlogLocation.destination(BlogLocation.directory(checkout, board.get()),
          new BlogReceipts(checkout, board.get()).publication(ticket)
              .flatMap(PublicationDbo::separateRepository)).resolve("site");
      final RepositoryFiles files = new RepositoryFiles(checkout.getParent());
      final List<byte[]> images = new ArrayList<>();
      final String folder = prefix.substring(0, prefix.lastIndexOf('/') + 1);
      for (final String name : post.images()) {
        try (final InputStream input = files.input(site.resolve(folder).resolve(name))) {
          final byte[] image = input.readNBytes(MAX_BYTES + 1);
          if (image.length > MAX_BYTES) {
            return Optional.empty();
          }
          images.add(image);
        }
      }
      return digest(images.stream()).equals(post.imageDigest())
          ? Optional.of(ScreenshotGrid.png(images)) : Optional.empty();
    } catch (final IOException | IllegalArgumentException unavailable) {
      return Optional.empty();
    }
  }

  static String digest(Stream<byte[]> images) {
    try {
      final MessageDigest digest = MessageDigest.getInstance("SHA-256");
      images.forEachOrdered(digest::update);
      return HexFormat.of().formatHex(digest.digest());
    } catch (final NoSuchAlgorithmException failure) {
      throw new IllegalStateException(failure);
    }
  }
}

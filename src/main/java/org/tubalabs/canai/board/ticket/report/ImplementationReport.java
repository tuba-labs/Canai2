package org.tubalabs.canai.board.ticket.report;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.tubalabs.canai.tools.PortableFilename;

/** The only public content supplied by the implementation agent. */
public record ImplementationReport(List<String> paragraphs, List<Image> images,
                                   Optional<String> video, Excitement excitement) {
  public ImplementationReport {
    // Saved replies through implementation-v8 have no rating.
    excitement = Objects.requireNonNullElse(excitement, Excitement.AVERAGE);
    paragraphs = List.copyOf(paragraphs);
    images = validatedImages(images);
    if (paragraphs.size() < 2 || paragraphs.size() > 4
        || paragraphs.stream().anyMatch(ImplementationReport::blank)) {
      throw new IllegalArgumentException("Expected 2 to 4 paragraphs.");
    }
  }

  public static List<Image> validatedImages(List<Image> references) {
    final List<Image> images = List.copyOf(references);
    if (images.size() > 4) {
      throw new IllegalArgumentException("Expected up to 4 images.");
    }
    final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    for (final Image image : images) {
      if (!names.add(image.file())) {
        throw new IllegalArgumentException("Use a distinct filename for each screenshot.");
      }
    }
    return images;
  }

  public record Image(String file, String alt) {
    public Image {
      if (!PortableFilename.valid(file)
          || !file.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,99}\\.(png|jpg|jpeg)") || blank(alt)) {
        throw new IllegalArgumentException("Expected a screenshot filename and alt text.");
      }
    }
  }

  private static boolean blank(String text) {
    return text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
  }
}

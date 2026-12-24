package org.tubalabs.canai.board.ticket.subtask;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;

/** A selection from the verified outputs for one item at one cursor position. */
public record SubtaskImage(String name, UUID fileId, String alt) {
  public SubtaskImage {
    Objects.requireNonNull(fileId);
    if (!name.matches("media-[1-9][0-9]*[.]png") || alt.isBlank()) {
      throw new IllegalArgumentException("Expected a registered screenshot and description.");
    }
  }

  public static List<SubtaskImage> validated(List<SubtaskImage> images) {
    if (images == null) {
      return List.of();
    }
    ImplementationReport.validatedImages(images.stream()
        .map(image -> new ImplementationReport.Image(image.name(), image.alt())).toList());
    if (images.stream().map(SubtaskImage::fileId).distinct().count() != images.size()) {
      throw new IllegalArgumentException("Repeated screenshot.");
    }
    return List.copyOf(images);
  }
}

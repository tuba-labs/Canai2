package org.tubalabs.canai.board.ticket.subtask;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;

@RequiredArgsConstructor
public final class SubtaskImages {
  private static final String FULL = "image.png";
  private static final String THUMB = "thumbnail.png";
  private final ChildRecords<SubtaskImageDbo> records;
  private final ChildRecords<SubtaskAttemptDbo> attempts;

  public record Verified(SubtaskImage reference, ReportScreenshot screenshot) {
  }

  public List<SubtaskImageDbo> list(TicketId ticket, UUID attempt) {
    final List<SubtaskImageDbo> images = new ArrayList<>();
    for (int index = 0; index < 4; index++) {
      final Optional<SubtaskImageDbo> image =
          records.find(ticket, SubtaskImageDbo.key(ticket, attempt, index));
      if (image.isEmpty() || !image.get().attempt().equals(attempt)) {
        break;
      }
      images.add(image.get());
    }
    return List.copyOf(images);
  }

  void stage(TicketWrite write, TicketId ticket, UUID attempt, List<Verified> images)
      throws IOException {
    for (int index = 0; index < images.size(); index++) {
      final Verified image = images.get(index);
      final SubtaskImage ref = image.reference();
      final UUID id = SubtaskImageDbo.key(ticket, attempt, index);
      records.stage(write, new SubtaskImageDbo(ticket, id, attempt, index, ref.name(),
          ref.fileId(), ref.alt()), Optional.empty());
      final TicketWrite.Staged child = write.child(records.document().folder(), id);
      try (final InputStream input = image.screenshot().content()) {
        child.upload(FULL, input);
      }
      try (final InputStream thumb = image.screenshot().thumbnail()) {
        child.upload(THUMB, thumb);
      }
    }
  }

  void remove(TicketWrite write, List<SubtaskImageDbo> pending) {
    pending.forEach(image -> records.stageRemoval(write, image.id()));
  }

  public byte[] png(TicketId ticket, UUID id, boolean thumbnail) {
    return records.board().readAt(ticket, directory -> {
      final SubtaskImageDbo image = records.require(directory, id);
      attempts.require(directory, image.attempt());
      if (!id.equals(SubtaskImageDbo.key(ticket, image.attempt(), image.position()))) {
        throw new IOException("Mismatched verification image.");
      }
      try (final InputStream input = records.board().files().input(
          records.directory(directory, id).resolve(thumbnail ? THUMB : FULL))) {
        return ReportScreenshot.readPng(input);
      }
    });
  }
}

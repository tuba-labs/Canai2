package org.tubalabs.canai.app.report;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.report.Excitement;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Public projection only. No prompt, attachment, feedback, identity or repository objects. */
public record ReportSnapshot(int revision, Article article, List<Article> index,
                             List<Iteration> iterations,
                             Optional<Details> details, Optional<UUID> videos) {
  public ReportSnapshot {
    index = List.copyOf(index);
    iterations = List.copyOf(iterations);
  }

  public record Article(TicketId ticket, String title, OffsetDateTime published, Status status,
                        String path, String preview) {
  }

  public enum Status {
    TESTING, RESUBMITTED, APPROVED, READY, ARCHIVED, REJECTED, CORRECTION, REVERT_PENDING,
    WITHDRAWN
  }

  public record Iteration(int number, List<String> paragraphs, List<Image> images,
                          List<Update> updates, Optional<Video> video, Excitement excitement) {
    public Iteration {
      paragraphs = List.copyOf(paragraphs);
      images = List.copyOf(images);
      updates = List.copyOf(updates);
    }

    public String excerpt() {
      final String text = paragraphs.getFirst().strip().replaceAll("\\s+", " ");
      return text.codePointCount(0, text.length()) <= 240 ? text
          : text.substring(0, text.offsetByCodePoints(0, 239)).stripTrailing() + "…";
    }
  }

  public record Video(String url, String caption) {
  }

  public record Image(String alt, byte[] png) {
    public Image {
      png = png.clone();
    }

    @Override
    public byte[] png() {
      return png.clone();
    }
  }

  public record Update(OffsetDateTime at, Status status, List<Goal> goals,
                       Optional<TicketId> replacement) {
    public Update {
      goals = List.copyOf(goals);
    }
  }

  public record Goal(String text, TestResult result, Optional<OffsetDateTime> tested) {
  }

  public record Details(OffsetDateTime created, TicketPriority priority, List<Attempt> runs) {
    public Details {
      runs = List.copyOf(runs);
    }
  }

  public record Attempt(PromptType step, RunTiming timing) {
  }
}

package org.tubalabs.canai.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.tools.ProgressReporter;

/** Stream board actions when requested, keeping the normal form redirect for other clients. */
@Component
@RequiredArgsConstructor
public final class BoardBatchResponse {
  private final ObjectMapper json;
  private final BoardActivity activity;

  public String send(String board, HttpHeaders headers, HttpServletResponse response,
      RedirectAttributes redirect,
      Function<ProgressReporter, Result> batch) {
    if (headers.getAccept().stream().anyMatch(MediaType.APPLICATION_NDJSON::includes)) {
      stream(board, response, batch);
      return null;
    }
    final Result result = batch.apply(ProgressReporter.NONE);
    if (result.succeeded() > 0) {
      activity.written(board);
    }
    if (!result.trashed().isEmpty()) {
      redirect.addFlashAttribute("trashedInvestigations", result.trashed());
    }
    if (!result.issues().isEmpty()) {
      redirect.addFlashAttribute("ticketActionError", String.join(" ", result.issues()));
    }
    return "redirect:/r/{id}/";
  }

  void stream(String board, HttpServletResponse response, Function<ProgressReporter, ?> batch) {
    new OperationStream(json, "Could not finish the board action.").writeProgress(response,
        updates -> {
          final Object result = batch.apply(updates);
          if (result instanceof Result items && items.succeeded() > 0
              || result instanceof RetryFailedBatch.Result retries && !retries.queued().isEmpty()) {
            activity.written(board);
          }
          return ResponseEntity.ok(result);
        });
  }

  public static void checking(ProgressReporter updates, int done, int total, String item) {
    updates.update(OptionalInt.of(100 * done / total),
        done + " of " + total + " processed. Checking " + item + "…");
  }

  public record Result(int total, int succeeded, List<String> issues, List<UUID> trashed) {
    public Result(int total, List<String> issues) {
      this(total, total - issues.size(), issues, List.of());
    }
  }
}

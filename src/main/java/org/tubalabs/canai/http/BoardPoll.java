package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.SessionScope;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;

/** Keep a bounded set of recent views per session so tabs can poll independently. */
@Component
@SessionScope
class BoardPoll {
  private static final List<String> OVERVIEW = List.of("creation", "branchProblems", "runningPlacement",
      "testingBranch", "intellijUrl", "activeRelease", "releaseRunning", "releaseReview",
      "releaseMessage", "releaseRecovery", "includedTickets", "investigations",
      "investigationProgress", "interviewUsage", "investigationCosts", "investigationError",
      "appPromptUpdate", "boardPromptUpdate", "ticketDataStale", "pendingCount", "deployment",
      "ticketTemplates", "boardEvents", "autoHideNeedsInput", "autoHideRunning", "quickRegister",
      "quickYolo", "quickReady", "showDeployNow", "openTestUrl");
  private final Map<String, View> recent = new LinkedHashMap<>();

  synchronized void prepare(HttpServletRequest request, HttpServletResponse response,
      ModelAndView page) {
    response.setHeader("Cache-Control", "private, no-store");
    final Map<String, Object> model = page.getModel();
    if (!(model.get("boardRows") instanceof BoardRows rows)) {
      return;
    }
    final View next = View.from(model, rows);
    final View previous = recent.get(request.getHeader("X-Canai-Board-Revision"));
    if (next.equals(previous)) {
      page.clear();
      response.setStatus(HttpServletResponse.SC_NO_CONTENT);
      return;
    }
    page.addObject("reuseCards", next.reusable(previous));
    final String revision = UUID.randomUUID().toString();
    page.addObject("boardRevision", revision);
    recent.put(revision, next);
    if (recent.size() > 8) {
      recent.remove(recent.keySet().iterator().next());
    }
  }

  record View(String board, BoardRows rows, boolean reviewsAvailable,
              boolean showWhip, boolean deployed, List<Object> overview) {
    static View from(Map<String, Object> model, BoardRows rows) {
      final BoardBaseDbo board = (BoardBaseDbo) model.get("board");
      return new View(board.id(), rows, model.containsKey("reviewCounts"),
          Boolean.TRUE.equals(model.get("showWhip")), Boolean.TRUE.equals(model.get("deployed")),
          OVERVIEW.stream().map(model::get).toList());
    }

    Set<TicketId> reusable(View previous) {
      final boolean reuse = previous != null && previous.board().equals(board)
          && previous.reviewsAvailable() == reviewsAvailable && previous.deployed() == deployed
          && previous.showWhip() == showWhip;
      return reuse ? rows.reusable(previous.rows()) : Set.of();
    }
  }
}

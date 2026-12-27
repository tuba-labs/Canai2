package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.activity.BoardActivity.Subscription;
import org.tubalabs.canai.tools.ManualClock;

class BoardRequestsTest {
  private final ManualClock clock = new ManualClock(Instant.EPOCH);
  private final BoardActivity activity = new BoardActivity(clock);
  private final BoardRequests requests = new BoardRequests(activity);
  private final MockHttpServletRequest request = new MockHttpServletRequest();
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final FlashMap flash = new FlashMap();

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void acceptedTicketChangeExtendsTheWindow(String method) {
    check(method, "/r/{id}/tickets/{ticketId}/actions/{action}", 302, false);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/r/{id}/tickets/{ticketId}/see",
      "/r/{id}/knowledge/entries/{entry}/delete"})
  void acceptedBoardChangesExtendTheWindow(String path) {
    check("POST", path, 302, false);
  }

  @ParameterizedTest
  @CsvSource({
      "/r/{id}/tickets/{ticketId}/see,400",
      "/r/{id}/tickets,400", "/r/{id}/tickets,500", "/r/{id}/tickets,302",
      "/r/{id}/tickets/statistics,200", "/r/{id}/investigations/statistics,200",
      "/r/{id}/lens/rpc,200", "/r/{id}/problems/check,302",
      "/mcp/boards/{boardId},200", "/r/{id}/tickets/new/template,302",
      "/r/{id}/dreams/{run}/{review}/rewrite,200", "/r/{id}/settings/jobs/preview,302",
      "/r/{id}/settings/heartbeat,200", "/r/{id}/tickets/{ticketId}/conversation,200",
      "/r/{id}/tickets/{ticketId}/heartbeat,204", "/r/{id}/investigations/{key}/events,200"
  })
  void rejectedOrReadOnlyPostsDoNotExtendTheWindow(String path, int status) {
    if (path.equals("/r/{id}/tickets") && status == 302) {
      flash.put("ticketActionError", "Stale version");
    }
    check("POST", path, status, true);
  }

  private void check(String method, String path, int status, boolean expired) {
    request.setMethod(method);
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, path);
    request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("id", "team"));
    request.setAttribute(DispatcherServlet.OUTPUT_FLASH_MAP_ATTRIBUTE, flash);
    response.setStatus(status);
    try (final Subscription ignored = activity.subscribe("team")) {
      clock.advance(Duration.ofMinutes(29));
      requests.postHandle(request, response, this,
          status == 302 ? new ModelAndView("redirect:/r/{id}/") : null);
      clock.advance(Duration.ofMinutes(1));
      assertThat(activity.paused("team")).isEqualTo(expired);
    }
  }
}

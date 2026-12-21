package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.LocalRequest;
import org.tubalabs.canai.http.YoloAccess;

/** Cover shared ticket routes, including attachments, feedback and the ordinary ticket editor. */
@Component
@RequiredArgsConstructor
final class YoloTicketAccess implements HandlerInterceptor, WebMvcConfigurer {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final YoloAccess access;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/r/*/tickets/**");
  }

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
      throws IOException {
    final Object path = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
    if (LocalRequest.direct(request) || !(path instanceof Map<?, ?> variables)) {
      return true;
    }
    final Object key = variables.containsKey("ticketId")
        ? variables.get("ticketId") : variables.get("ticket");
    if (!(key instanceof String value) || !(variables.get("id") instanceof String id)) {
      return true;
    }
    final Optional<BoardBaseDbo> board = boards.find(id);
    final TicketId ticket = TicketController.parseTicketId(value);
    if (board.isEmpty() || !tickets.forBoard(board.get()).isYolo(ticket)) {
      return true;
    }
    if ("POST".equals(request.getMethod())) {
      FormToken.require(request.getSession(), Objects.toString(
          request.getParameter("ticketToken"), ""), "Reopen this YOLO ticket.");
    }
    access.require(request, board.get());
    return true;
  }
}

package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorViewResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;

@Component
final class PageErrorView implements ErrorViewResolver {
  private static final Pattern BOARD_PAGE =
      Pattern.compile("/r/([A-Za-z0-9][A-Za-z0-9_-]{0,63})/.+");

  @Override
  public ModelAndView resolveErrorView(HttpServletRequest request, HttpStatus status,
      Map<String, Object> model) {
    final ModelAndView page = new ModelAndView("error");
    final boolean read = "GET".equals(request.getMethod());
    page.addObject("status", status.value());
    page.addObject("timestamp", model.get("timestamp"));
    page.addObject("retry", read && status.is5xxServerError());
    page.addObject("heading", switch (status) {
      case NOT_FOUND -> "Page not found";
      case FORBIDDEN -> "Access denied";
      case BAD_REQUEST -> "Invalid request";
      default -> read ? "Canai couldn’t load this page" : "Canai couldn’t complete this request";
    });
    page.addObject("detail", switch (status) {
      case NOT_FOUND -> "Check the link. The page may have moved or been removed.";
      case FORBIDDEN -> "You don’t have permission to access this page.";
      case BAD_REQUEST -> "Check the link or the information you submitted.";
      default -> read ? "If this keeps happening, report the error code and time below."
          : "Check whether your changes were saved before submitting again.";
    });
    final Matcher board = BOARD_PAGE.matcher(String.valueOf(model.get("path")));
    if (board.matches()) {
      page.addObject("boardId", board.group(1));
    }
    return page;
  }
}

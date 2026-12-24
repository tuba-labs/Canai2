package org.tubalabs.canai.http;

import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.board.InvalidSetting;

/** Guarded editors retain their own drafts. Never put submitted access data in the response. */
public final class FormError {
  private FormError() {
  }

  public static ModelAndView invalid(IllegalArgumentException failure) {
    return fragment(HttpStatus.BAD_REQUEST, failure.getMessage())
        .addObject("field", InvalidSetting.fieldOf(failure).orElse(null));
  }

  static ModelAndView storage(String message) {
    return fragment(HttpStatus.INTERNAL_SERVER_ERROR, message);
  }

  public static ModelAndView fragment(HttpStatus status, String message) {
    final ModelAndView error = new ModelAndView("fragments/form-error");
    error.setStatus(status);
    return error.addObject("message", message);
  }
}

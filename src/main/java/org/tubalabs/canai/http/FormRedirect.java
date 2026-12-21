package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

/** Let the browser navigate once, preserving the redirect fragment and Spring flash attributes. */
final class FormRedirect extends HttpServletResponseWrapper {
  FormRedirect(HttpServletResponse response) {
    super(response);
  }

  @Override
  public void sendRedirect(String location) {
    setStatus(SC_NO_CONTENT);
    setHeader("X-Canai-Location", location);
  }
}

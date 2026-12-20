package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;

public final class LocalRequest {
  private LocalRequest() {
  }

  public static boolean direct(HttpServletRequest request) {
    final String host = request.getHeader("Host");
    final String origin = request.getHeader("Origin");
    final String port = ":" + request.getLocalPort();
    return Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1").contains(request.getRemoteAddr())
        && host != null && Set.of("127.0.0.1" + port, "localhost" + port, "[::1]" + port)
            .contains(host.toLowerCase(Locale.ROOT))
        && (origin == null || origin.equals("http://" + host))
        && Collections.list(request.getHeaderNames()).stream().noneMatch(name ->
            name.equalsIgnoreCase("Forwarded")
                || name.toLowerCase(Locale.ROOT).startsWith("x-forwarded-"));
  }
}

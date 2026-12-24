package org.tubalabs.canai.app.settings;

import java.net.URI;
import java.net.URISyntaxException;
import org.tubalabs.canai.board.InvalidSetting;

final class PublicBlogUrl {
  private static final String FORMAT = "Enter a public HTTPS blog directory without credentials, "
      + "port, query or fragment. Use letters, numbers, dots, hyphens and underscores in paths.";

  private PublicBlogUrl() {
  }

  static String normalize(String value) {
    final URI uri;
    try {
      uri = new URI(value);
    } catch (final URISyntaxException invalid) {
      throw new InvalidSetting("publicUrl", FORMAT, invalid);
    }
    if (!"https".equals(uri.getScheme()) || uri.getHost() == null
        || !uri.getHost().equals(uri.getRawAuthority())
        || !uri.getHost().matches("(?i)[a-z0-9.-]+\\.[a-z]{2,}")
        || uri.getQuery() != null || uri.getFragment() != null || value.length() > 1024
        || !uri.getRawPath().matches("(/[A-Za-z0-9_.-]+)*/?")
        || !uri.normalize().equals(uri) || uri.getPath().contains("/../")
        || uri.getPath().endsWith("/..")) {
      throw new InvalidSetting("publicUrl", FORMAT);
    }
    return value.endsWith("/") ? value : value + "/";
  }
}

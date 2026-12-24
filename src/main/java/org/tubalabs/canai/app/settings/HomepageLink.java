package org.tubalabs.canai.app.settings;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.InvalidSetting;

@Getter
@RequiredArgsConstructor
public enum HomepageLink {
  TESTING("Testing branch"),
  SOURCE("Source repository"),
  NONE("None"),
  OTHER("Other");

  private final String label;

  public Optional<String> validate(String value) {
    if (this != OTHER) {
      return Optional.empty();
    }
    final String message = "Enter a complete HTTP or HTTPS homepage link without credentials.";
    try {
      final URI uri = new URI(value.strip());
      if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getPort() > 65535
          || !("https".equalsIgnoreCase(uri.getScheme())
          || "http".equalsIgnoreCase(uri.getScheme()))
          || value.length() > 2048) {
        throw new InvalidSetting("otherUrl", message);
      }
      return Optional.of(uri.toASCIIString());
    } catch (final URISyntaxException invalid) {
      throw new InvalidSetting("otherUrl", message, invalid);
    }
  }
}

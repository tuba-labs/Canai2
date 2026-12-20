package org.tubalabs.canai.app.report.video;

import java.net.URI;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Client;

/** The original registration file has no revision. */
@Builder(toBuilder = true)
record YouTubeClientDbo(String clientId, String clientSecret, URI redirectUri, UUID revision) {
  YouTubeClientDbo {
    if (revision == null) {
      revision = new UUID(0, 0);
    }
  }

  Client client() {
    return new Client(clientId, clientSecret, redirectUri);
  }

  @Override
  public String toString() {
    return "YouTube OAuth client";
  }
}

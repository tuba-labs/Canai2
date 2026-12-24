package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.youtube.YouTubeApi;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Client;

final class YouTubeClientSettings {
  private YouTubeClientSettings() {
  }

  static URI callback(String board, String value) {
    final URI redirect;
    try {
      redirect = URI.create(value);
    } catch (final IllegalArgumentException invalid) {
      throw new InvalidSetting("redirectUri", "Enter the complete callback URL.");
    }
    final String host = redirect.getHost();
    if (host == null || redirect.getRawUserInfo() != null || redirect.getPort() == 0
        || redirect.getPort() > 65535 || redirect.getRawQuery() != null
        || redirect.getRawFragment() != null
        || !redirect.getRawPath().equals("/r/" + board + "/settings/youtube/callback")
        || !("https".equals(redirect.getScheme()) || "http".equals(redirect.getScheme())
        && ("localhost".equals(host) || "127.0.0.1".equals(host)))) {
      throw new InvalidSetting("redirectUri", "Use this board’s callback path with HTTPS "
          + "or HTTP on localhost or 127.0.0.1. Omit credentials, queries and fragments.");
    }
    return redirect;
  }

  static YouTubeClientDbo prepare(Optional<YouTubeClientDbo> saved, String id,
      String secret, URI callback) {
    final boolean same = saved.filter(client -> id.equals(client.clientId())).isPresent();
    if (!same && !id.matches("[A-Za-z0-9_-]{1,256}\\.apps\\.googleusercontent\\.com")) {
      throw new InvalidSetting("clientId", "Copy the Google web client ID ending in "
          + ".apps.googleusercontent.com.");
    }
    if (secret.isBlank() && !same) {
      throw new InvalidSetting("clientSecret",
          "Enter the client secret for this Google client ID.");
    }
    if (!secret.isBlank() && !secret.matches("[A-Za-z0-9._~-]{1,512}")) {
      throw new InvalidSetting("clientSecret", "Paste the client secret without spaces or quotes.");
    }
    final String merged = secret.isBlank() ? saved.orElseThrow().clientSecret() : secret;
    final boolean inId = id.contains(merged)
        || saved.filter(old -> id.contains(old.clientSecret())).isPresent();
    if (inId || callback.toString().contains(merged)
        || saved.filter(old -> callback.toString().contains(old.clientSecret())).isPresent()) {
      throw new InvalidSetting(inId ? "clientId" : "redirectUri",
          "Enter the client secret only in the private field.");
    }
    return same ? saved.orElseThrow().toBuilder().clientSecret(merged).redirectUri(callback)
        .revision(UUID.randomUUID()).build()
        : new YouTubeClientDbo(id, merged, callback, UUID.randomUUID());
  }

  static void verify(YouTubeApi api, Client replacement, YouTubeSettingsDbo channel) {
    try {
      final String access = api.refresh(replacement, channel.refreshToken());
      if (api.channel(access).id().equals(channel.channel().id())) {
        return;
      }
    } catch (final IOException | RuntimeException failure) {
      // Never forward token endpoint errors.
    }
    throw new InvalidSetting("clientSecret", "Could not verify the replacement. "
        + "Check the client secret, Google access and connectivity. Saved settings unchanged.");
  }
}

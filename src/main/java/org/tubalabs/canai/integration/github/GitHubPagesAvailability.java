package org.tubalabs.canai.integration.github;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.notification.ArticleAvailability;

@Component
final class GitHubPagesAvailability implements ArticleAvailability {
  private static final Pattern MARKER = Pattern.compile(
      "<meta name=\"canai-revision\" content=\"([0-9]{1,10})\"");
  private final HttpClient client = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(4)).build();

  @Override
  public boolean available(URI url, int revision) {
    if (!"https".equals(url.getScheme()) || url.getHost() == null
        || !url.getHost().matches("[a-z0-9_-]+\\.github\\.io") || url.getPort() != -1
        || url.getUserInfo() != null) {
      return false;
    }
    final HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(8))
        .header("Range", "bytes=0-2047").GET().build();
    try {
      final HttpResponse<String> response = client.send(request,
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return (response.statusCode() == 200 || response.statusCode() == 206)
          && deployed(response.body(), revision);
    } catch (final IOException failure) {
      return false;
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  static boolean deployed(String html, int revision) {
    final Matcher marker = MARKER.matcher(html);
    return marker.find() && Long.parseLong(marker.group(1)) >= revision;
  }
}

package org.tubalabs.canai.integration.github;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.notification.ArticleAvailability;

@Component
final class GitHubPagesAvailability implements ArticleAvailability {
  private static final Pattern MARKER = Pattern.compile(
      "<meta name=\"canai-revision\" content=\"([0-9]{1,10})\"");

  @Override
  public boolean available(URI url, int revision) {
    if (!"https".equals(url.getScheme()) || url.getHost() == null
        || !url.getHost().matches("(?i)[a-z0-9.-]+\\.[a-z]{2,}") || url.getPort() != -1
        || url.getUserInfo() != null || url.getQuery() != null || url.getFragment() != null) {
      return false;
    }
    try {
      for (final InetAddress address : InetAddress.getAllByName(url.getHost())) {
        if (!publicAddress(address)) {
          return false;
        }
      }
      return check(url, revision);
    } catch (final IOException failure) {
      return false;
    }
  }

  private static boolean check(URI url, int revision) throws IOException {
    final HttpsURLConnection connection = (HttpsURLConnection) url.toURL().openConnection();
    try {
      connection.setInstanceFollowRedirects(false);
      connection.setConnectTimeout(4000);
      connection.setReadTimeout(8000);
      connection.setRequestProperty("Range", "bytes=0-2047");
      final int status = connection.getResponseCode();
      if (status != 200 && status != 206) {
        return false;
      }
      // A custom server can ignore Range. Only read the header containing the revision.
      try (final InputStream input = connection.getInputStream()) {
        return deployed(new String(input.readNBytes(2048), StandardCharsets.UTF_8), revision);
      }
    } finally {
      connection.disconnect();
    }
  }

  static boolean publicAddress(InetAddress address) {
    final byte[] bytes = address.getAddress();
    if (bytes.length == 16) {
      return (bytes[0] & 0xe0) == 0x20;
    }
    return !address.isSiteLocalAddress() && !address.isLinkLocalAddress()
        && !address.isLoopbackAddress() && bytes[0] != 0 && (bytes[0] & 0xff) < 224
        && !(bytes[0] == 100 && (bytes[1] & 0xc0) == 64);
  }

  static boolean deployed(String html, int revision) {
    final Matcher marker = MARKER.matcher(html);
    return marker.find() && Long.parseLong(marker.group(1)) >= revision;
  }
}

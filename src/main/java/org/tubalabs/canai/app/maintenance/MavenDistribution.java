package org.tubalabs.canai.app.maintenance;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Only this pinned distribution can reach the installer. Redirects are disabled. */
@Component
class MavenDistribution {
  static final String NAME = "apache-maven-3.9.11";
  static final String URL = "https://repo.maven.apache.org/maven2/org/apache/maven/"
      + "apache-maven/3.9.11/" + NAME + "-bin.zip";
  static final String SHA256 = "0d7125e8c91097b36edb990ea5934e6c68b4440eef4ea96510a0f6815e7eeadb";

  byte[] download() throws IOException {
    final HttpRequest request = HttpRequest.newBuilder(URI.create(URL))
        .timeout(Duration.ofMinutes(2)).build();
    try (final HttpClient client = HttpClient.newHttpClient()) {
      final HttpResponse<InputStream> response =
          client.send(request, HttpResponse.BodyHandlers.ofInputStream());
      try (final InputStream input = response.body()) {
        if (response.statusCode() != 200) {
          throw new IOException("Distribution unavailable.");
        }
        return verified(input.readNBytes(10_000_000));
      }
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Download interrupted.", interrupted);
    }
  }

  static byte[] verified(byte[] archive) throws IOException {
    if (!SHA256.equals(MaintenanceTarget.digest(archive))) {
      throw new IOException("Distribution failed integrity verification.");
    }
    return archive;
  }
}

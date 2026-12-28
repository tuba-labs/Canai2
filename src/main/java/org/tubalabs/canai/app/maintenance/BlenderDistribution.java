package org.tubalabs.canai.app.maintenance;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.path.BlenderRelease;

/** Stream the large archive to private staging and check the pin before opening any entries. */
@Component
class BlenderDistribution {
  void download(BlenderRelease release, Path archive) throws IOException {
    final HttpRequest request = HttpRequest.newBuilder(URI.create(release.url()))
        .timeout(Duration.ofMinutes(15)).build();
    try (final HttpClient client = HttpClient.newHttpClient()) {
      client.send(request, response -> {
        if (response.statusCode() != 200
            || response.headers().firstValueAsLong("Content-Length").orElse(-1)
            != release.bytes()) {
          throw new IllegalArgumentException("Unexpected Blender download response.");
        }
        return HttpResponse.BodySubscribers.ofFile(archive, CREATE_NEW, WRITE);
      });
    } catch (final InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IOException("Blender download interrupted.", interrupted);
    }
    verify(archive, release.sha256());
  }

  static void verify(Path archive, String expected) throws IOException {
    try (final InputStream input = Files.newInputStream(archive, NOFOLLOW_LINKS)) {
      if (!MaintenanceTarget.digest(input).equals(expected)) {
        throw new IOException("Blender release checksum mismatch.");
      }
    }
  }
}

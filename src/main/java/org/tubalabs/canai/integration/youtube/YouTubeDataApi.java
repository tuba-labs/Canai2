package org.tubalabs.canai.integration.youtube;

import static java.net.http.HttpRequest.BodyPublishers.noBody;
import static java.net.http.HttpRequest.BodyPublishers.ofByteArray;
import static java.net.http.HttpRequest.BodyPublishers.ofString;
import static org.tubalabs.canai.integration.youtube.GoogleHttp.api;
import static org.tubalabs.canai.integration.youtube.GoogleHttp.required;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Delegate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
final class YouTubeDataApi implements YouTubeApi {
  private static final String DATA = "https://www.googleapis.com/youtube/v3/";
  private static final String PATH = "/upload/youtube/v3/videos";
  private static final URI INSERT = URI.create("https://www.googleapis.com" + PATH
      + "?uploadType=resumable&part=snippet,status&notifySubscribers=false");
  private final GoogleHttp http;
  @Delegate
  private final GoogleAuthorization authorization;

  @Override
  public Channel channel(String token) throws IOException {
    final URI uri = URI.create(DATA + "channels?part=id,snippet&mine=true");
    final JsonNode channels = http.read(http.send(api(uri, token))).path("items");
    if (channels.size() != 1) {
      throw new IOException("Select one YouTube channel.");
    }
    final JsonNode channel = channels.get(0);
    return new Channel(required(channel, "id"), required(channel.path("snippet"), "title"));
  }

  @Override
  public boolean available(String token, String channel, String video) throws IOException {
    final URI uri = URI.create(DATA + "videos?part=snippet&id=" + video);
    final JsonNode items = http.read(http.send(api(uri, token))).path("items");
    if (!items.isArray()) {
      throw new IOException("Cannot verify YouTube video.");
    }
    return items.size() == 1 && channel.equals(items.get(0).path("snippet")
        .path("channelId").asText());
  }

  @Override
  public URI begin(String token, Upload upload, int size) throws IOException {
    final String body = new JsonMapper().writeValueAsString(Map.of(
        "snippet", Map.of("title", upload.title(), "description", upload.description(),
            "categoryId", "28"),
        "status", Map.of("privacyStatus", upload.visibility(),
            "selfDeclaredMadeForKids", upload.kids(),
            "containsSyntheticMedia", upload.synthetic())));
    final HttpResponse<String> response = http.send(api(INSERT, token)
        .header("X-Upload-Content-Length", Integer.toString(size))
        .header("X-Upload-Content-Type", "video/webm")
        .header("Content-Type", "application/json; charset=UTF-8").POST(ofString(body)));
    if (response.statusCode() != 200) {
      throw new IOException("Cannot start YouTube upload.");
    }
    return session(URI.create(response.headers().firstValue("Location").orElseThrow()));
  }

  private static URI session(URI uri) throws IOException {
    if (!"https".equals(uri.getScheme()) || !Set.of("www.googleapis.com",
        "youtube.googleapis.com").contains(uri.getRawAuthority())
        || !PATH.equals(uri.getRawPath()) || uri.getRawQuery() == null
        || uri.getFragment() != null) {
      throw new IOException("Unexpected YouTube upload destination.");
    }
    return uri;
  }

  @Override
  public Progress probe(String token, URI session, int size) throws IOException {
    return progress(api(session(session), token)
        .header("Content-Range", "bytes */" + size).PUT(noBody()), size);
  }

  @Override
  public Progress send(String token, URI session, byte[] video, int offset) throws IOException {
    final String range = "bytes " + offset + "-" + (video.length - 1) + "/" + video.length;
    return progress(api(session(session), token).header("Content-Type", "video/webm")
        .header("Content-Range", range).PUT(ofByteArray(video, offset, video.length - offset)),
        video.length);
  }

  private Progress progress(HttpRequest.Builder request, int size) throws IOException {
    final HttpResponse<String> response = http.send(request);
    if (response.statusCode() == 404 || response.statusCode() == 410) {
      throw new ExpiredSession();
    }
    if (response.statusCode() != 308) {
      return new Progress(Optional.of(required(http.read(response), "id")), size, 0);
    }
    final Optional<String> range = response.headers().firstValue("Range");
    int offset = 0;
    if (range.isPresent()) {
      final String value = range.get();
      if (!value.matches("bytes=0-[0-9]{1,9}")) {
        throw new IOException("Invalid YouTube range.");
      }
      offset = Integer.parseInt(value.substring(8)) + 1;
      if (offset >= size) {
        throw new IOException("Missing YouTube completion receipt.");
      }
    }
    return new Progress(Optional.empty(), offset,
        response.headers().firstValueAsLong("Retry-After").orElse(0));
  }
}

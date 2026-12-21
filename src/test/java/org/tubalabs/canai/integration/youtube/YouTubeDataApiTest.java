package org.tubalabs.canai.integration.youtube;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Client;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Upload;

class YouTubeDataApiTest {
  private static final String URL =
      "https://www.googleapis.com/upload/youtube/v3/videos?upload_id=x";
  private final Queue<HttpResponse<String>> responses = new ArrayDeque<>();
  private final Queue<HttpRequest> calls = new ArrayDeque<>();
  private final GoogleHttp http = new GoogleHttp() {
    @Override
    HttpResponse<String> send(HttpRequest.Builder builder) {
      calls.add(builder.build());
      return responses.remove();
    }
  };
  private final YouTubeApi api = new YouTubeDataApi(http, new GoogleAuthorization(http));

  @Test
  void requestsOnlyUsedScopesAndKeepsSecretsOutOfRedirects() {
    final Client client = new Client("client", "secret", URI.create("https://example.test"));
    final String url = api.authorize(client, "nonce", "verifier").toString();
    assertThat(url).startsWith("https://accounts.google.com/")
        .contains("state=nonce", "youtube.upload", "youtube.readonly", "code_challenge_method=S256",
            "access_type=offline", "prompt=consent").doesNotContain("secret", "verifier");
  }

  @Test
  void checksGoogleDestinationAndResumesFromInclusiveRange() throws IOException {
    enqueue(200, Map.of("Location", List.of(URL)), "");
    enqueue(308, Map.of("Range", List.of("bytes=0-6")), "");
    enqueue(201, Map.of(), "{\"id\":\"abcdefghijk\"}");
    final URI session = api.begin("token", new Upload("Test", "Demo", "private", false, true), 10);
    final HttpRequest begin = calls.remove();
    assertThat(begin.uri().toString()).contains("uploadType=resumable", "notifySubscribers=false");
    assertThat(begin.headers().firstValue("X-Upload-Content-Length")).contains("10");
    final int offset = api.probe("token", session, 10).offset();
    assertThat(offset).isEqualTo(7);
    assertThat(calls.remove().headers().firstValue("Content-Range")).contains("bytes */10");
    assertThat(api.send("token", session, new byte[10], offset).video()).contains("abcdefghijk");
    final HttpRequest put = calls.remove();
    assertThat(put.headers().firstValue("Content-Range")).contains("bytes 7-9/10");
    assertThat(put.bodyPublisher().orElseThrow().contentLength()).isEqualTo(3);
    for (final String other : List.of(URL.replace("https", "http"),
        URL.replace(".com", ".com@example.org"), URL.replace("videos", "channels"))) {
      assertThrows(IOException.class, () -> api.probe("token", URI.create(other), 10));
    }
    assertThat(calls).isEmpty();
  }

  @Test
  void distinguishesInvalidReceiptsFromUnstartedAndExpiredUploads() throws IOException {
    enqueue(308, Map.of(), "");
    enqueue(308, Map.of("Range", List.of("bytes=2-3")), "");
    enqueue(201, Map.of(), "{}");
    enqueue(404, Map.of(), "");
    final URI session = URI.create(URL);
    assertThat(api.probe("token", session, 100).offset()).isZero();
    assertThrows(IOException.class, () -> api.probe("token", session, 100));
    assertThrows(IOException.class, () -> api.probe("token", session, 100));
    assertThrows(YouTubeApi.ExpiredSession.class, () -> api.probe("token", session, 100));
  }

  @SuppressWarnings("unchecked")
  private void enqueue(int status, Map<String, List<String>> headers, String json) {
    final HttpResponse<String> response = mock(HttpResponse.class);
    when(response.statusCode()).thenReturn(status);
    when(response.headers()).thenReturn(HttpHeaders.of(headers, (key, value) -> true));
    when(response.body()).thenReturn(json);
    responses.add(response);
  }
}

package org.tubalabs.canai.integration.notification.discord;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Flow.Subscriber;
import java.util.concurrent.Flow.Subscription;
import org.tubalabs.canai.integration.notification.NotificationProvider;

public final class DiscordFixture {
  private final ObjectMapper json = new ObjectMapper();
  private final HttpClient client = mock(HttpClient.class);
  private final Queue<HttpResponse<String>> responses = new ConcurrentLinkedQueue<>();
  private final List<HttpRequest> requests = new CopyOnWriteArrayList<>();
  private final Clock clock = mock(Clock.class);

  public DiscordFixture() throws IOException, InterruptedException {
    when(client.<String>send(any(), any())).thenAnswer(call -> {
      requests.add(call.getArgument(0));
      if (responses.isEmpty()) {
        throw new AssertionError("Unexpected Discord request");
      }
      return responses.remove();
    });
  }

  public NotificationProvider provider() {
    return new DiscordProvider(json, client, clock);
  }

  void fail(IOException failure) throws IOException, InterruptedException {
    doThrow(failure).when(client).send(any(), any());
  }

  void now(long millis) {
    when(clock.millis()).thenReturn(millis);
  }

  public void reply(int status, String body) {
    reply(status, body, Map.of());
  }

  @SuppressWarnings("unchecked")
  void reply(int status, String body, Map<String, List<String>> headers) {
    final HttpResponse<String> response = mock(HttpResponse.class);
    when(response.statusCode()).thenReturn(status);
    when(response.body()).thenReturn(body);
    when(response.headers()).thenReturn(HttpHeaders.of(headers, (name, value) -> true));
    responses.add(response);
  }

  public List<HttpRequest> requests() {
    return List.copyOf(requests);
  }

  public JsonNode body(int index) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    requests.get(index).bodyPublisher().orElseThrow().subscribe(new Subscriber<>() {
      @Override
      public void onSubscribe(Subscription subscription) {
        subscription.request(Long.MAX_VALUE);
      }

      @Override
      public void onNext(ByteBuffer buffer) {
        final byte[] part = new byte[buffer.remaining()];
        buffer.get(part);
        bytes.writeBytes(part);
      }

      @Override
      public void onError(Throwable failure) {
        throw new AssertionError(failure);
      }

      @Override
      public void onComplete() {
      }
    });
    return json.readTree(bytes.toByteArray());
  }
}

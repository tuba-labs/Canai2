package org.tubalabs.canai.integration.youtube;

import static java.net.http.HttpRequest.BodyPublishers.ofString;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class GoogleHttp {
  private final HttpClient http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
  private final JsonMapper json = new JsonMapper();

  static String form(Map<String, String> fields) {
    return fields.entrySet().stream()
        .map(field -> field.getKey() + "=" + URLEncoder.encode(field.getValue(), UTF_8))
        .collect(Collectors.joining("&"));
  }

  static HttpRequest.Builder api(URI uri, String token) {
    return HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token);
  }

  HttpResponse<String> post(String path, Map<String, String> fields) throws IOException {
    return send(HttpRequest.newBuilder(URI.create("https://oauth2.googleapis.com/" + path))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(ofString(form(fields))));
  }

  HttpResponse<String> send(HttpRequest.Builder builder) throws IOException {
    try {
      return http.send(builder.timeout(Duration.ofSeconds(60)).build(),
          HttpResponse.BodyHandlers.ofString(UTF_8));
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("YouTube request interrupted.", e);
    }
  }

  JsonNode read(HttpResponse<String> response) throws IOException {
    if (response.statusCode() != 200 && response.statusCode() != 201) {
      throw new IOException("YouTube returned HTTP " + response.statusCode());
    }
    return json.readTree(response.body());
  }

  static String required(JsonNode node, String name) throws IOException {
    final String value = node.path(name).asText("");
    if (value.isBlank()) {
      throw new IOException("Missing YouTube response field.");
    }
    return value;
  }
}

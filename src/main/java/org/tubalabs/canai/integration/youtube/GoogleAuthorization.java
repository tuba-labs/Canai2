package org.tubalabs.canai.integration.youtube;

import static org.tubalabs.canai.integration.youtube.GoogleHttp.form;
import static org.tubalabs.canai.integration.youtube.GoogleHttp.required;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Client;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Grant;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Revoked;

@Component
@RequiredArgsConstructor
class GoogleAuthorization {
  private static final String SCOPES = "https://www.googleapis.com/auth/youtube.upload "
      + "https://www.googleapis.com/auth/youtube.readonly";
  private final GoogleHttp http;

  public URI authorize(Client client, String state, String verifier) {
    return URI.create("https://accounts.google.com/o/oauth2/v2/auth?" + form(Map.of(
        "client_id", client.clientId(), "redirect_uri", client.redirectUri().toString(),
        "response_type", "code", "scope", SCOPES, "access_type", "offline", "prompt", "consent",
        "state", state, "code_challenge", challenge(verifier), "code_challenge_method", "S256")));
  }

  private static String challenge(String verifier) {
    try {
      return Base64.getUrlEncoder().withoutPadding().encodeToString(
          MessageDigest.getInstance("SHA-256")
              .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public Grant exchange(Client client, String code, String verifier) throws IOException {
    final JsonNode token = http.read(http.post("token", Map.of("client_id", client.clientId(),
        "client_secret", client.clientSecret(), "code", code, "code_verifier", verifier,
        "redirect_uri", client.redirectUri().toString(), "grant_type", "authorization_code")));
    final List<String> granted = List.of(required(token, "scope").split(" "));
    if (!granted.containsAll(List.of(SCOPES.split(" ")))) {
      throw new IOException("YouTube channel access and uploads must both be authorized.");
    }
    return new Grant(required(token, "access_token"), required(token, "refresh_token"));
  }

  public String refresh(Client client, String refreshToken) throws IOException {
    final HttpResponse<String> response = http.post("token", Map.of("client_id", client.clientId(),
        "client_secret", client.clientSecret(), "refresh_token", refreshToken,
        "grant_type", "refresh_token"));
    if (response.statusCode() == 400 && new JsonMapper().readTree(response.body())
        .path("error").asText().equals("invalid_grant")) {
      throw new Revoked();
    }
    return required(http.read(response), "access_token");
  }

  public void revoke(String refreshToken) throws IOException {
    final HttpResponse<String> response = http.post("revoke", Map.of("token", refreshToken));
    if (response.statusCode() == 400 && new JsonMapper().readTree(response.body())
        .path("error").asText().equals("invalid_token")) {
      return;
    }
    if (response.statusCode() != 200) {
      throw new IOException("Cannot revoke YouTube access.");
    }
  }
}

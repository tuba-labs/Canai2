package org.tubalabs.canai.integration.github;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class GitHubAppJwt {
  private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
  private static final String HEADER = BASE64.encodeToString(
      "{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.US_ASCII));

  private final ObjectMapper json;
  private final String appId;
  private final String keyFile;

  GitHubAppJwt(ObjectMapper json, @Value("${CANAI_GITHUB_APP_ID:}") String appId,
      @Value("${CANAI_GITHUB_APP_PRIVATE_KEY_FILE:}") String keyFile) {
    this.json = json;
    this.appId = appId.strip();
    this.keyFile = keyFile.strip();
  }

  boolean configured() {
    return !appId.isEmpty() && !keyFile.isEmpty();
  }

  String sign() {
    if (!configured()) {
      throw new GitHubAppException("Configure the GitHub App on the Canai server first.");
    }
    try {
      final long now = Instant.now().getEpochSecond();
      final byte[] claims = json.writeValueAsBytes(
          Map.of("iss", appId, "iat", now - 60, "exp", now + 480));
      final String payload = HEADER + "." + BASE64.encodeToString(claims);
      final Signature signature = Signature.getInstance("SHA256withRSA");
      signature.initSign(RsaPrivateKey.read(Path.of(keyFile)));
      signature.update(payload.getBytes(StandardCharsets.US_ASCII));
      return payload + "." + BASE64.encodeToString(signature.sign());
    } catch (final IOException | GeneralSecurityException | IllegalArgumentException e) {
      throw new GitHubAppException("Could not use the GitHub App private key on the server.", e);
    }
  }
}

package org.tubalabs.canai.integration.youtube;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;

public interface YouTubeApi {
  URI authorize(Client client, String state, String verifier);

  Grant exchange(Client client, String code, String verifier) throws IOException;

  String refresh(Client client, String refreshToken) throws IOException;

  Channel channel(String token) throws IOException;

  void revoke(String refreshToken) throws IOException;

  URI begin(String token, Upload upload, int size) throws IOException;

  Progress probe(String token, URI session, int size) throws IOException;

  Progress send(String token, URI session, byte[] video, int offset) throws IOException;

  boolean available(String token, String channel, String video) throws IOException;

  record Client(String clientId, String clientSecret, URI redirectUri) {
    @Override
    public String toString() {
      return "YouTube OAuth client";
    }
  }

  record Channel(String id, String title) {
  }

  record Grant(String access, String refresh) {
    @Override
    public String toString() {
      return "YouTube grant";
    }
  }

  record Upload(String title, String description, String visibility, boolean kids,
                boolean synthetic) {
  }

  record Progress(Optional<String> video, int offset, long retrySeconds) {
  }

  class ExpiredSession extends IOException {
  }

  class Revoked extends IOException {
  }
}

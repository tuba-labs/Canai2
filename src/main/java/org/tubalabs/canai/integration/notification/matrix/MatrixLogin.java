package org.tubalabs.canai.integration.notification.matrix;

import java.nio.file.Path;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

/** Private stdin/stdout exchange. Only predefined feedback may cross into the editor. */
public interface MatrixLogin {
  Reply check(Path root, Credentials credentials);

  record Credentials(String homeserver, String sender, String device, String password,
                     String accessToken, String room, boolean allowPlain) {
    @Override
    public String toString() {
      return "[private Matrix credentials]";
    }
  }

  record Reply(String code, String accessToken) {
    public void requireSuccess() {
      final String advice = switch (code) {
        case "IDENTIFIED", "PLAIN", "ENCRYPTED" -> "";
        case "PASSWORD" -> "Sign-in failed. Check the full sender ID and password.";
        case "UNSUPPORTED" -> "Password sign-in unavailable. Choose Advanced access token "
            + "and supply a dedicated device ID and token from your homeserver.";
        case "IDENTITY" -> "Sender or device mismatch. Use the exact account and device "
            + "that own this session.";
        case "CONSENT" -> "This room is unencrypted. Allow unencrypted delivery for this room "
            + "or choose an encrypted room.";
        case "TLS" -> "Check the HTTPS certificate and hostname. For a private CA, set "
            + "NODE_EXTRA_CA_CERTS to its PEM file and restart Canai.";
        case "REDIRECT" -> "Redirect refused. Enter the final HTTPS homeserver URL and prefix.";
        case "NODE" -> "Install Node.js 24 or newer on the Canai service PATH.";
        case "SDK" -> "Encrypted room. Install @matrix-org/matrix-sdk-crypto-nodejs@0.8.0 "
            + "with its native binary in notifications/matrix.";
        case "NETWORK" -> "Check the homeserver URL, connectivity and TLS, then reconnect.";
        case "LIMIT" -> "Matrix rate limit reached. Wait before reconnecting.";
        case "AUTH", "MEMBERSHIP", "PERMISSION", "ROOM", "ENCRYPTION" ->
            DeliveryFeedback.valueOf(code).getMessage();
        default -> "Check the Matrix client API URL and supported authentication methods.";
      };
      if (!advice.isEmpty()) {
        throw new IllegalArgumentException(advice);
      }
    }

    @Override
    public String toString() {
      return "[private Matrix login result]";
    }
  }
}

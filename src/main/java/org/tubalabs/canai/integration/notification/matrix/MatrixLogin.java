package org.tubalabs.canai.integration.notification.matrix;

import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

/** Only predefined feedback may cross the private login boundary into the editor. */
public interface MatrixLogin {
  Reply check(Credentials credentials);

  /** Best-effort cleanup if a checked password login cannot be saved. */
  default void retire(String homeserver, String accessToken) {
  }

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
        case "TLS" -> "Check the HTTPS certificate and hostname. For a private CA, add it "
            + "to the Canai JVM trust store and restart Canai.";
        case "REDIRECT" -> "Redirect refused. Enter the final HTTPS homeserver URL and prefix.";
        case "NETWORK" -> "Check the homeserver URL, connectivity and TLS, then reconnect.";
        case "LIMIT" -> "Matrix rate limit reached. Wait before reconnecting.";
        case "DENIED" -> "The homeserver denied access to room state. Check room access "
            + "and the sender's permission to read state.";
        case "UNKNOWN_ROOM" -> "Room not found. Check the internal room ID and homeserver.";
        case "MEMBERSHIP" -> "The Matrix sender has not joined this room. Invite the sender "
            + "and accept the invitation.";
        case "ENCRYPTION" -> "Cannot verify room encryption. Check the room's Megolm settings.";
        case "AUTH", "PERMISSION", "ROOM" ->
            DeliveryFeedback.valueOf(code).getMessage();
        default -> "Check the Matrix client API URL and supported authentication methods.";
      };
      if (!advice.isEmpty()) {
        final String field = switch (code) {
          case "PASSWORD" -> "matrixPassword";
          case "UNSUPPORTED" -> "matrixSession";
          case "IDENTITY" -> "device";
          case "AUTH" -> "accessToken";
          case "CONSENT" -> "allowPlain";
          case "REDIRECT" -> "homeserver";
          case "UNKNOWN_ROOM", "ROOM" -> "room";
          default -> "";
        };
        if (field.isEmpty()) {
          throw new IllegalArgumentException(advice);
        }
        throw new InvalidSetting(field, advice);
      }
    }

    @Override
    public String toString() {
      return "[private Matrix login result]";
    }
  }
}

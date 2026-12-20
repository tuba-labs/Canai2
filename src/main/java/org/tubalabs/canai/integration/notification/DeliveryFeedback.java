package org.tubalabs.canai.integration.notification;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Only allow predefined text across the private provider boundary. */
@Getter
@RequiredArgsConstructor
public enum DeliveryFeedback {
  ENCRYPTED("Delivered with end-to-end encryption."),
  PLAIN("Delivered to an unencrypted room."),
  SETUP("Check Node.js 24+, the private session or device file and, for encrypted rooms, "
      + "@matrix-org/matrix-sdk-crypto-nodejs@0.8.0 in notifications/matrix."),
  MATRIX_STORAGE("Check the board session under notifications/matrix. Keep it outside Git, "
      + "remove links and restrict access to the service account and administrators "
      + "(0700 directories, 0600 files on Unix)."),
  AUTH("Matrix session expired or invalid. Reconnect or replace the device token."),
  MEMBERSHIP("Check the room ID. Invite the Matrix sender and accept the invitation."),
  PERMISSION("Grant the Matrix sender permission to post in this room."),
  TRUST("Verify all joined Matrix devices and update the trusted fingerprints."),
  KEYS("Check Matrix device keys and one-time keys. Reconnect recipient devices."),
  ENCRYPTION("Check Matrix encryption, the store passphrase and the original device state."),
  ROOM("Check Matrix room encryption state and explicit permission for unencrypted delivery."),
  PARENT("Check access to the original Matrix event and room history."),
  LIMIT("Matrix rate limit reached. Canai will retry after the server delay."),
  NETWORK("Check Matrix connectivity and TLS. Canai will retry."),
  REJECTED("Check Matrix room settings and homeserver support for this request.");

  private final String message;
}

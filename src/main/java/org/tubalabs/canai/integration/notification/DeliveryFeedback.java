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
  TRUST("Encrypted delivery blocked. Verify all joined devices and update trusted fingerprints. "
      + "For a board sender, open Review devices and refresh. Remove trust for retired devices."),
  KEYS("Open Review devices. Reconnect recipients to publish device and one-time keys, "
      + "then refresh. Use a fresh device ID for a replaced device."),
  ENCRYPTION("Check room encryption. Restore the original Matrix store, identity and "
      + "passphrase together or reconnect with a fresh device. Never reset an existing ID."),
  ROOM("Cannot confirm Matrix room protection. Check encryption on the homeserver. "
      + "Only deliberately unencrypted rooms can use explicit plaintext permission."),
  PARENT("Check access to the original Matrix event and room history."),
  LIMIT("Matrix rate limit reached. Canai will retry after the server delay."),
  NETWORK("Check Matrix connectivity and TLS. Canai will retry."),
  REJECTED("Check Matrix room settings and homeserver support for this request.");

  private final String message;
}

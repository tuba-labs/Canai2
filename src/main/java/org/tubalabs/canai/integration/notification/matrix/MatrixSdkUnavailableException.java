package org.tubalabs.canai.integration.notification.matrix;

public final class MatrixSdkUnavailableException extends IllegalArgumentException {
  MatrixSdkUnavailableException() {
    this("Encrypted room. Canai couldn’t load Matrix SDK 0.8.0 and its native binary.");
  }

  MatrixSdkUnavailableException(String message) {
    super(message);
  }
}

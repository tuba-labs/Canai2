package org.tubalabs.canai.integration.notification.matrix.session;

/** Independent of the SDK directory. The digest selects the last committed ciphertext. */
record MatrixIdentityDbo(int version, String owner, String signing, String identity,
                         String salt, int slot, String digest) {
  @Override
  public String toString() {
    return "[private Matrix device identity]";
  }
}

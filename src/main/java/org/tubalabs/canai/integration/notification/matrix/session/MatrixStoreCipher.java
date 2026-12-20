package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

final class MatrixStoreCipher {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int NONCE = 12;
  private final SecretKeySpec key;
  private final byte[] owner;

  MatrixStoreCipher(String passphrase, String salt, String owner) throws GeneralSecurityException {
    this.owner = owner.getBytes(UTF_8);
    final PBEKeySpec spec = new PBEKeySpec(passphrase.toCharArray(),
        Base64.getDecoder().decode(salt), 600_000, 256);
    try {
      key = new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
          .generateSecret(spec).getEncoded(), "AES");
    } finally {
      spec.clearPassword();
    }
  }

  static String salt() {
    final byte[] bytes = new byte[16];
    RANDOM.nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }

  static String digest(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (final GeneralSecurityException unavailable) {
      throw new IllegalStateException(unavailable);
    }
  }

  byte[] seal(byte[] data) throws GeneralSecurityException {
    final byte[] nonce = new byte[NONCE];
    RANDOM.nextBytes(nonce);
    final byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(data);
    return ByteBuffer.allocate(NONCE + encrypted.length).put(nonce).put(encrypted).array();
  }

  byte[] open(byte[] data) throws GeneralSecurityException {
    return cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(data, NONCE))
        .doFinal(data, NONCE, data.length - NONCE);
  }

  private Cipher cipher(int mode, byte[] nonce) throws GeneralSecurityException {
    final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key, new GCMParameterSpec(128, nonce));
    cipher.updateAAD(owner);
    return cipher;
  }
}

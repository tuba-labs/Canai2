package org.tubalabs.canai.integration.github;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

final class RsaPrivateKey {
  // PrivateKeyInfo version zero and rsaEncryption algorithm identifier.
  private static final byte[] PKCS8_HEADER =
      HexFormat.of().parseHex("020100300d06092a864886f70d0101010500");

  private RsaPrivateKey() {
  }

  static PrivateKey read(Path file) throws IOException, GeneralSecurityException {
    final String pem = Files.readString(file, StandardCharsets.US_ASCII).strip();
    final boolean pkcs1 = pem.startsWith("-----BEGIN RSA PRIVATE KEY-----");
    final String type = pkcs1 ? "RSA PRIVATE KEY" : "PRIVATE KEY";
    final String begin = "-----BEGIN " + type + "-----";
    final String end = "-----END " + type + "-----";
    if (!pem.startsWith(begin) || !pem.endsWith(end)) {
      throw new InvalidKeySpecException("Expected a PEM-encoded RSA private key.");
    }
    final byte[] key = Base64.getDecoder().decode(
        pem.substring(begin.length(), pem.length() - end.length()).replaceAll("\\s+", ""));
    final byte[] encoded = pkcs1 ? pkcs8(key) : key;
    return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(encoded));
  }

  private static byte[] pkcs8(byte[] pkcs1) {
    final ByteArrayOutputStream content = new ByteArrayOutputStream();
    content.writeBytes(PKCS8_HEADER);
    content.writeBytes(der(0x04, pkcs1));
    return der(0x30, content.toByteArray());
  }

  private static byte[] der(int tag, byte[] bytes) {
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    output.write(tag);
    final int size = bytes.length;
    if (size < 128) {
      output.write(size);
    } else {
      final int count = (Integer.SIZE - Integer.numberOfLeadingZeros(size) + 7) / 8;
      output.write(0x80 | count);
      for (int shift = (count - 1) * 8; shift >= 0; shift -= 8) {
        output.write(size >>> shift);
      }
    }
    output.writeBytes(bytes);
    return output.toByteArray();
  }
}

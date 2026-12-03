package org.tubalabs.canai.integration.ai.prompts.template;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

public record PromptReview(
    PromptType type,
    Optional<String> overrideText,
    Optional<String> reviewedDefault,
    String bundled,
    PromptTemplate inherited) {
  public enum Choice {
    KEEP, USE_BUNDLED, INHERIT, SAVE
  }

  public boolean hasUpdate() {
    return reviewedDefault.filter(previous -> !sameText(previous, bundled)).isPresent();
  }

  public String editorText() {
    return overrideText.orElse(inherited.text());
  }

  public boolean hasCustomAppDefault() {
    return inherited.origin() == Origin.APP && !sameText(inherited.text(), bundled);
  }

  public String revision() {
    final MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
    for (final String field : List.of(type.name(), inherited.origin().name(), inherited.text(),
        Boolean.toString(overrideText.isPresent()), overrideText.orElse(""),
        reviewedDefault.orElse(""), bundled)) {
      final byte[] content = field.getBytes(UTF_8);
      digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(content.length).array());
      digest.update(content);
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  static boolean sameText(String first, String second) {
    return normalize(first).equals(normalize(second));
  }

  private static String normalize(String text) {
    return text.replace("\r\n", "\n").replace('\r', '\n');
  }
}

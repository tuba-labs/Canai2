package org.tubalabs.canai.integration.ai.prompts.contract;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.tubalabs.canai.tools.PortableFilename;

/** Either an opaque, attempt-local reference or an inline attachment. */
public record AnswerFile(String name, String text, String base64, UUID fileId) {
  public AnswerFile {
    final int sources = (text == null ? 0 : 1) + (base64 == null ? 0 : 1)
        + (fileId == null ? 0 : 1);
    if (!PortableFilename.valid(name) || sources != 1) {
      throw new IllegalArgumentException("Invalid answer file.");
    }
  }

  public byte[] content() {
    if (fileId != null) {
      throw new IllegalStateException("Generated files must be collected by their attempt.");
    }
    return text != null ? text.getBytes(StandardCharsets.UTF_8) : Base64.getDecoder().decode(base64);
  }
}

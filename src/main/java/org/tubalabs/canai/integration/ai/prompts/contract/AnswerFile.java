package org.tubalabs.canai.integration.ai.prompts.contract;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.tubalabs.canai.tools.PortableFilename;

/** The engine supplies bytes in the reply, never a path to read from the host. */
public record AnswerFile(String name, String text, String base64) {
  public AnswerFile {
    if (!PortableFilename.valid(name) || (text == null) == (base64 == null)) {
      throw new IllegalArgumentException("Invalid answer file.");
    }
  }

  public byte[] content() {
    return text != null ? text.getBytes(StandardCharsets.UTF_8) : Base64.getDecoder().decode(base64);
  }
}

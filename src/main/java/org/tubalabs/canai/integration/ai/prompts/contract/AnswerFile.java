package org.tubalabs.canai.integration.ai.prompts.contract;

import java.util.UUID;
import org.tubalabs.canai.integration.ai.export.ExportRequest;
import org.tubalabs.canai.tools.PortableFilename;

/** Only saved replies may contain legacy text or base64. Their bytes are already stored. */
public record AnswerFile(String name, String text, String base64, UUID fileId,
                         ExportRequest.Format format, Integer byteCount, Integer start,
                         Integer step) {
  public AnswerFile {
    final int sources = (text == null ? 0 : 1) + (base64 == null ? 0 : 1)
        + (fileId == null ? 0 : 1) + (format == null ? 0 : 1);
    if (!PortableFilename.valid(name) || sources != 1) {
      throw new IllegalArgumentException("Invalid answer file.");
    }
  }

  public ExportRequest recipe() {
    return new ExportRequest(name, format, byteCount, start, step);
  }

  public AnswerFile generated(UUID id) {
    return new AnswerFile(name, null, null, id, null, null, null, null);
  }
}

package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;
import org.tubalabs.canai.tools.PortableFilename;

/** Keep identity, summary and legacy key with the entry through a storage rename. */
@JsonIgnoreProperties("title")
record ProductHeader(UUID id, String key, String summary,
                     @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean forceFact) {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String PREFIX = "canai-product-v1\t";

  static boolean present(String text) {
    return text.startsWith(PREFIX);
  }

  static String write(MemoryDbo entry) throws IOException {
    final ProductHeader header = new ProductHeader(entry.entryId(), entry.memoryId(),
        entry.memorySummary(), entry.forceFact());
    return PREFIX + JSON.writeValueAsString(header) + "\n" + MemoryFile.write(entry);
  }

  static MemoryDbo read(String text) throws IOException {
    final int end = text.indexOf('\n');
    if (end < 0) {
      throw new IOException("Missing product body.");
    }
    final ProductHeader header = JSON.readValue(text.substring(PREFIX.length(), end),
        ProductHeader.class);
    if (header.id == null || header.key == null || !PortableFilename.valid(header.key)) {
      throw new IOException("Invalid product identity.");
    }
    final MemoryDbo entry = MemoryFile.read(header.key, text.substring(end + 1));
    return entry.toBuilder().entryId(header.id).forceFact(header.forceFact)
        .memorySummary(header.summary == null || header.summary.isBlank()
            ? entry.memorySummary() : header.summary).build();
  }
}

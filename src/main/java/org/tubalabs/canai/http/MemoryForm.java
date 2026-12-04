package org.tubalabs.canai.http;

import java.util.Arrays;
import java.util.List;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.tools.PortableFilename;

record MemoryForm(String filename, String categories, String body) {
  MemoryDbo draft() {
    if (!PortableFilename.valid(filename)) {
      throw new IllegalArgumentException("Enter a filename such as build-notes.md.");
    }
    final List<String> names = categories.isBlank() ? List.of()
        : Arrays.stream(categories.split(",", -1)).map(String::strip)
            .map(MemoryCategoryName::require).distinct().toList();
    return MemoryDbo.draft(filename, names, body);
  }
}

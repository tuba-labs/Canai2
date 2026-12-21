package org.tubalabs.canai.app.usage;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class UsageFiles {
  static final JsonMapper JSON = JsonMapper.builder().addModule(new Jdk8Module())
      .defaultPropertyInclusion(JsonInclude.Value.construct(JsonInclude.Include.NON_ABSENT,
          JsonInclude.Include.ALWAYS)).build();

  private UsageFiles() {
  }

  static Path directory(Path folder) throws IOException {
    if (Files.isSymbolicLink(folder)) {
      throw new IOException("Linked usage directory.");
    }
    return Files.createDirectories(folder);
  }

  static <T> T read(Path file, Class<T> type) throws IOException {
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("Missing usage data.");
    }
    return JSON.readValue(Files.readAllBytes(file), type);
  }

  static void save(Path file, Object data) throws IOException {
    final Path temp = Files.createTempFile(file.getParent(), "usage-", ".tmp");
    try {
      Files.write(temp, JSON.writeValueAsBytes(data));
      Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}

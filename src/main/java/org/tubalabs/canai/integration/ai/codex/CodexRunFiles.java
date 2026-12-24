package org.tubalabs.canai.integration.ai.codex;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.tubalabs.canai.integration.ai.HarnessRequest;

record CodexRunFiles(Path directory) {
  static CodexRunFiles prepare(HarnessRequest request) throws IOException {
    final Path directory = Files.createDirectories(request.runDirectory().toAbsolutePath());
    final CodexRunFiles files = new CodexRunFiles(directory);
    if (Files.exists(files.response(), LinkOption.NOFOLLOW_LINKS)) {
      throw new FileAlreadyExistsException(files.response().toString());
    }
    Files.writeString(files.prompt(), request.prompt(), StandardOpenOption.CREATE_NEW,
        StandardOpenOption.WRITE);
    Files.createFile(files.stdout());
    Files.createFile(files.stderr());
    return files;
  }

  Path prompt() {
    return directory.resolve("prompt.md");
  }

  Path stdout() {
    return directory.resolve("stdout.jsonl");
  }

  Path stderr() {
    return directory.resolve("stderr.log");
  }

  Path response() {
    return directory.resolve("response.txt");
  }
}

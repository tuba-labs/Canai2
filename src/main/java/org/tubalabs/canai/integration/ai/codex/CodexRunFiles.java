package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;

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

  HarnessResult readResult(ObjectMapper json) throws IOException {
    return new HarnessResult(Files.readString(response()), Optional.empty(),
        CodexUsage.read(stdout(), json));
  }
}

package org.tubalabs.canai.app.usage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

record LogStamp(String identity, long length, String modified) {
  static LogStamp read(Path log) throws IOException {
    final BasicFileAttributes attributes = Files.readAttributes(log, BasicFileAttributes.class,
        LinkOption.NOFOLLOW_LINKS);
    if (!attributes.isRegularFile()) {
      throw new IOException("Expected a regular usage log.");
    }
    return new LogStamp(attributes.fileKey() + "/" + attributes.creationTime(), attributes.size(),
        attributes.lastModifiedTime().toString());
  }
}

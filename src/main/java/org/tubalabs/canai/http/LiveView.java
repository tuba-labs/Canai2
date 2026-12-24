package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.Optional;

/** Owned by one stream writer. The first read is complete, later reads are relative to it. */
@FunctionalInterface
public interface LiveView {
  Optional<Object> read() throws IOException;
}

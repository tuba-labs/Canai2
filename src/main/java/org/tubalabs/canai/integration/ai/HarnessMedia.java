package org.tubalabs.canai.integration.ai;

import java.io.InputStream;

/** Synchronous output from a trusted harness event. Never resolve model-supplied paths. */
public interface HarnessMedia {
  int maxBytes();

  void accept(String mimeType, InputStream content);
}

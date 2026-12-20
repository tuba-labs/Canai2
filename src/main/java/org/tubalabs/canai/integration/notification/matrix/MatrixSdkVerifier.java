package org.tubalabs.canai.integration.notification.matrix;

import java.nio.file.Path;

@FunctionalInterface
public interface MatrixSdkVerifier {
  boolean loads(Path sdk);
}

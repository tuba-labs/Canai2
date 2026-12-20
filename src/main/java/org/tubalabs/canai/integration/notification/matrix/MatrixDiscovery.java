package org.tubalabs.canai.integration.notification.matrix;

import java.nio.file.Path;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

/** Refresh the private device cache without sharing a room key or posting an event. */
public interface MatrixDiscovery {
  DeliveryFeedback refresh(Path directory, MatrixAddress destination);
}

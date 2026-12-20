package org.tubalabs.canai.integration.notification.matrix.session;

import java.io.IOException;
import lombok.Getter;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

@Getter
public final class MatrixDeviceException extends IOException {
  private final DeliveryFeedback feedback;
  private final long retryAt;

  MatrixDeviceException(DeliveryFeedback feedback) {
    this(feedback, 0);
  }

  MatrixDeviceException(DeliveryFeedback feedback, long retryAt) {
    super(feedback.getMessage());
    this.feedback = feedback;
    this.retryAt = retryAt;
  }
}

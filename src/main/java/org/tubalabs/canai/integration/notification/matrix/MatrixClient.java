package org.tubalabs.canai.integration.notification.matrix;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.BlogPost;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

interface MatrixClient {
  Response submit(Request request);

  record Preview(BlogPost post, String fallback) {
  }

  record Request(MatrixAddress destination, UUID transaction, String body, Optional<String> parent,
                 Optional<Path> directory, boolean trustAllDevices, Optional<Preview> preview) {
    @Override
    public String toString() {
      return "[private Matrix request]";
    }
  }

  record Response(String code, String event, long retryAt) {
    static Response failure(DeliveryFeedback feedback) {
      return new Response(feedback.name(), null, 0);
    }
  }
}

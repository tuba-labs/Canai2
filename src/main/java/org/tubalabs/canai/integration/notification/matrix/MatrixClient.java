package org.tubalabs.canai.integration.notification.matrix;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;

interface MatrixClient {
  Response submit(Request request);

  record Request(MatrixAddress destination, UUID transaction, String body, Optional<String> parent,
                 @JsonIgnore Optional<Path> directory, boolean trustAllDevices) {
    @JsonProperty("managed")
    boolean managed() {
      return directory.isPresent();
    }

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

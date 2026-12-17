package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.tubalabs.canai.integration.ai.HarnessProgress;

class OperationStreamTest {
  @Test
  @Timeout(5)
  void disconnectedClientDoesNotBlockDeliveryToTheRecorder() throws IOException {
    final HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getOutputStream()).thenThrow(new IOException("Disconnected"));
    final AtomicBoolean recorded = new AtomicBoolean();
    new OperationStream(new ObjectMapper(), "Unexpected failure").write(response, updates -> {
      for (int i = 0; i < 1000; i++) {
        updates.accept(new HarnessProgress(OptionalInt.empty(), "Reading"));
      }
      recorded.set(true);
      return ResponseEntity.internalServerError().body("Failed");
    });
    assertThat(recorded).isTrue();
  }

  @Test
  @Timeout(5)
  void preservesTheTerminalEventDuringABurst() throws IOException {
    final MockHttpServletResponse response = new MockHttpServletResponse();
    new OperationStream(new ObjectMapper(), "Unexpected failure").write(response, updates -> {
      for (int i = 0; i < 1000; i++) {
        updates.accept(new HarnessProgress(OptionalInt.empty(), "Reading"));
      }
      return ResponseEntity.internalServerError().body("Failed");
    });
    final String events = response.getContentAsString();
    assertThat(events).containsOnlyOnce("Failed");
    assertThat(events.lines().toList().getLast()).contains("Failed");
  }
}

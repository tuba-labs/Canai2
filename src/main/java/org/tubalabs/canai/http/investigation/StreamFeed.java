package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@FunctionalInterface
interface StreamFeed {
  void follow(SseEmitter emitter, String key, BooleanSupplier connected)
      throws IOException, InterruptedException;
}

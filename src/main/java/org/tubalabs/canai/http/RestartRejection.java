package org.tubalabs.canai.http;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.tubalabs.canai.app.restart.RestartPendingException;

@RestControllerAdvice
class RestartRejection {
  @ExceptionHandler(RestartPendingException.class)
  ResponseEntity<String> pending(RestartPendingException failure) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header("X-Canai-Restart", "AI").contentType(MediaType.TEXT_PLAIN)
        .body(failure.getMessage());
  }
}

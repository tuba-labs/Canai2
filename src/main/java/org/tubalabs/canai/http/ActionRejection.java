package org.tubalabs.canai.http;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ActionRejection {
  @ExceptionHandler(ActionForbidden.class)
  ResponseEntity<String> forbidden(ActionForbidden failure) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .header("X-Canai-Forbidden", failure.getMessage())
        .contentType(MediaType.TEXT_PLAIN).body(failure.getMessage());
  }
}

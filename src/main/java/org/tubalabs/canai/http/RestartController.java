package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.restart.RestartAdmission;

@RestController
@RequiredArgsConstructor
class RestartController {
  private final RestartAdmission admission;
  private final DisplaySession display;

  @GetMapping("/restart/status")
  ResponseEntity<RestartNotice> status() {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(RestartNotice.from(admission.status()));
  }

  @GetMapping("/restart/session")
  ResponseEntity<RestartNotice> session(HttpSession session) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header("X-Canai-Token", FormToken.forSession(session))
        .header("X-Canai-Display", display.partition())
        .body(RestartNotice.from(admission.status()));
  }
}
